#!/usr/bin/env python3
"""
Demo de transferencias simultaneas (caso 6). Usa SOLO las cuentas de la demo; no crea cuentas.

Uso en la EC2 App (Session Manager):   simultaneas        (20 a la vez)
                                        simultaneas 100    (100 a la vez)

Parte 1: N transferencias de $1.000 al mismo tiempo, desde la cuenta 5 (Cliente Demo E) hacia la 2 (Cliente Demo B).
Parte 2: carrera por el saldo. La cuenta 3 (Cliente Demo C) intenta N transferencias al mismo tiempo hacia la 2,
         cada una por 1/5 de su saldo: solo deben pasar 5 y la cuenta queda en $0, nunca en negativo.
Solo usa la biblioteca estandar de Python 3.
"""
import json, sys, threading, time, urllib.request, urllib.error, uuid

CUENTAS = "http://localhost:8081"
TRANSF = "http://localhost:8082"
ORIGEN, DESTINO, SALDO_JUSTO = 5, 2, 3
MONTO = 1000


def pedir(metodo, url, cuerpo=None, cabeceras=None):
    datos = json.dumps(cuerpo).encode() if cuerpo is not None else None
    req = urllib.request.Request(url, data=datos, method=metodo, headers={"Content-Type": "application/json", **(cabeceras or {})})
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, json.loads(r.read() or b"null")
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read() or b"null")
        except ValueError:
            return e.code, None
    except Exception as e:  # error de red
        return 0, {"mensaje": str(e)}


def clp(n):
    return "$" + f"{round(float(n)):,}".replace(",", ".")


def cuenta(id_):
    st, c = pedir("GET", f"{CUENTAS}/cuentas/{id_}")
    if st != 200:
        sys.exit(f"La cuenta N° {id_} no existe o el servicio de cuentas no responde (HTTP {st}).")
    if c["estado"] != "ACTIVA":
        sys.exit(f"La cuenta {c['numero']} ({c['titular']}) esta {c['estado']}: desbloqueala en la pagina y vuelve a intentar.")
    return c


def nombre(c):
    return f"{c['numero']} ({c['titular']})"


def transferir(origen, destino, monto):
    return pedir("POST", f"{TRANSF}/transferencias", {"origenId": origen, "destinoId": destino, "monto": monto},
                 {"Idempotency-Key": f"sim-{uuid.uuid4()}"})


def lanzar(n, origen, destino, monto):
    """Lanza n transferencias al mismo tiempo (todas esperan en una barrera y salen juntas)."""
    barrera = threading.Barrier(n)
    res = [None] * n

    def una(i):
        barrera.wait()
        res[i] = transferir(origen, destino, monto)

    hilos = [threading.Thread(target=una, args=(i,)) for i in range(n)]
    t0 = time.time()
    for h in hilos:
        h.start()
    for h in hilos:
        h.join()
    ok = sum(1 for st, d in res if d and d.get("estado") == "COMPLETADA")
    sin_fondos = sum(1 for st, d in res if d and d.get("codigo") == "FONDOS_INSUFICIENTES")
    return ok, sin_fondos, n - ok - sin_fondos, time.time() - t0


def main():
    n = int(sys.argv[1]) if len(sys.argv) > 1 else 20
    raya = "-" * 72
    print(f"\nDEMO: {n} TRANSFERENCIAS AL MISMO TIEMPO\n{raya}")

    # ---------------- Parte 1
    o, d = cuenta(ORIGEN), cuenta(DESTINO)
    if float(o["saldo"]) < n * MONTO:
        sys.exit(f"{nombre(o)} tiene {clp(o['saldo'])}: no alcanza para {n} x {clp(MONTO)}. Usa un numero menor o reinicia los datos.")
    oa, da = float(o["saldo"]), float(d["saldo"])
    print("PARTE 1: muchas transferencias a la vez entre dos cuentas")
    print(f"  Desde : {nombre(o)}  saldo {clp(oa)}")
    print(f"  Hacia : {nombre(d)}  saldo {clp(da)}")
    print(f"  Envio : {n} transferencias de {clp(MONTO)} exactamente al mismo tiempo...")
    ok, sf, err, seg = lanzar(n, o["id"], d["id"], MONTO)
    od, dd = float(cuenta(ORIGEN)["saldo"]), float(cuenta(DESTINO)["saldo"])
    print(f"  Resultado en {seg:.1f} s: {ok} completadas, {sf} rechazadas por fondos, {err} con error")
    print(f"  {nombre(o)}: {clp(oa)} -> {clp(od)}")
    print(f"  {nombre(d)}: {clp(da)} -> {clp(dd)}")
    cuadra = abs((oa - od) - ok * MONTO) < 0.01 and abs((dd - da) - ok * MONTO) < 0.01
    print(f"  {'OK' if cuadra else 'ERROR'}: salio {clp(oa - od)}, llego {clp(dd - da)}" + (" -> el dinero cuadra" if cuadra else " -> NO CUADRA"))
    print(raya)

    # ---------------- Parte 2
    p = cuenta(SALDO_JUSTO)
    if float(p["saldo"]) < 5:   # si quedo en $0 de una demo anterior, se recarga con una transferencia normal
        transferir(ORIGEN, SALDO_JUSTO, 1000)
        p = cuenta(SALDO_JUSTO)
    saldo_p = float(p["saldo"])
    monto2 = int(saldo_p // 5)
    print("PARTE 2: carrera por el saldo (nadie debe poder gastar dos veces el mismo dinero)")
    print(f"  Desde : {nombre(p)}  saldo {clp(saldo_p)}")
    print(f"  Hacia : {nombre(d)}")
    print(f"  Envio : {n} transferencias de {clp(monto2)} al mismo tiempo (el saldo alcanza para solo 5)...")
    ok2, sf2, err2, seg2 = lanzar(n, p["id"], d["id"], monto2)
    pd = float(cuenta(SALDO_JUSTO)["saldo"])
    print(f"  Resultado en {seg2:.1f} s: {ok2} completadas, {sf2} rechazadas por fondos insuficientes, {err2} con error")
    print(f"  {nombre(p)}: {clp(saldo_p)} -> {clp(pd)}")
    bien = ok2 == min(5, n) and pd >= 0
    print(f"  {'OK' if bien else 'ERROR'}: pasaron exactamente {ok2} y la cuenta {'no quedo en negativo' if pd >= 0 else 'QUEDO EN NEGATIVO'}")
    print(raya + "\nRecarga la pagina para ver los saldos y la auditoria.\n")


if __name__ == "__main__":
    main()
