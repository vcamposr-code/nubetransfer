#!/usr/bin/env python3
"""
Prueba de carga de NubeTransfer: rafagas de transferencias SIMULTANEAS cada vez mas grandes.

Que mide en cada rafaga:
  - cuantas respuestas hubo por codigo HTTP (201 ok, 422 sin fondos, 429 rate limit, 503 circuito, errores de red)
  - latencia p50 / p95 / maxima
  - que el dinero cuadre: la suma de los saldos de las cuentas de prueba no cambia y ningun saldo queda negativo
  - que los duplicados enviados al mismo tiempo (misma Idempotency-Key) no muevan dinero dos veces

Solo usa la biblioteca estandar de Python 3 (funciona en Windows, Linux y en la EC2).

Uso:
  # Por el gateway (incluye el rate limit de Nginx: 10 transferencias/s por IP, rafaga 20 -> 429 esperado)
  python3 tests/carga/prueba-carga.py --url http://<IP-gateway>

  # Directo a los servicios, sin rate limit (dentro de la EC2 App, por Session Manager)
  python3 tests/carga/prueba-carga.py --url http://localhost:8082 --cuentas-url http://localhost:8081

  # Carrera por el saldo: 1000 transferencias de 1 contra una cuenta con 50
  python3 tests/carga/prueba-carga.py --url http://localhost:8082 --cuentas-url http://localhost:8081 --carrera 1000

  # Elegir rafagas
  python3 tests/carga/prueba-carga.py --url http://localhost:8080 --rafagas 100,500,1000,2000
"""
import argparse
import json
import random
import statistics
import sys
import threading
import time
import urllib.error
import urllib.request
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal

TIMEOUT = 30


def http(metodo, url, cuerpo=None, cabeceras=None):
    datos = json.dumps(cuerpo).encode() if cuerpo is not None else None
    req = urllib.request.Request(url, data=datos, method=metodo)
    req.add_header("Content-Type", "application/json")
    for k, v in (cabeceras or {}).items():
        req.add_header(k, v)
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
            cuerpo_r = r.read()
            return r.status, cuerpo_r, time.perf_counter() - t0
    except urllib.error.HTTPError as e:
        return e.code, e.read(), time.perf_counter() - t0
    except Exception as e:  # timeout, conexion rechazada, reset
        return "ERROR_RED:" + type(e).__name__, b"", time.perf_counter() - t0


def crear_cuentas(cuentas_url, n, saldo):
    ids = []
    for i in range(n):
        st, b, _ = http("POST", f"{cuentas_url}/cuentas", {"titular": f"Carga {int(time.time())}-{i}", "saldoInicial": saldo})
        if st != 201:
            sys.exit(f"No se pudo crear la cuenta de prueba (HTTP {st}): {b[:200]!r}")
        ids.append(json.loads(b)["id"])
    return ids


def saldos(cuentas_url, ids):
    res = {}
    for i in ids:
        st, b, _ = http("GET", f"{cuentas_url}/cuentas/{i}/saldo")
        if st != 200:
            return None
        res[i] = Decimal(str(json.loads(b)["saldo"]))
    return res


def percentil(valores, p):
    if not valores:
        return 0.0
    v = sorted(valores)
    return v[min(len(v) - 1, int(round(p / 100 * (len(v) - 1))))]


def rafaga(url, ids, n, run, n_rafaga, duplicados_pct):
    """Lanza n transferencias a la vez (todas esperan en una barrera y salen juntas)."""
    trabajos = []
    for k in range(n):
        o, d = random.sample(ids, 2)
        trabajos.append({"key": f"carga-{run}-{n_rafaga}-{k}", "origenId": o, "destinoId": d, "monto": random.randint(1, 5000)})
    # duplicados: misma clave y mismo cuerpo, enviados en la misma rafaga
    n_dup = int(n * duplicados_pct)
    for k in range(n_dup):
        trabajos.append(dict(trabajos[k]))
    random.shuffle(trabajos)

    barrera = threading.Barrier(len(trabajos))
    resultados = [None] * len(trabajos)

    def enviar(idx):
        t = trabajos[idx]
        barrera.wait()
        st, b, dt = http("POST", f"{url}/transferencias",
                         {"origenId": t["origenId"], "destinoId": t["destinoId"], "monto": t["monto"]},
                         {"Idempotency-Key": t["key"]})
        tid = None
        try:
            j = json.loads(b)
            tid = j.get("id") or j.get("transferId")
        except Exception:
            pass
        resultados[idx] = (t["key"], st, dt, tid)

    t0 = time.perf_counter()
    with ThreadPoolExecutor(max_workers=len(trabajos)) as ex:
        list(ex.map(enviar, range(len(trabajos))))
    total = time.perf_counter() - t0
    return resultados, total, n_dup


def carrera(url, cuentas_url, n, run):
    """Una cuenta con saldo 50 y N transferencias de 1 a la vez: deben pasar exactamente 50 y el saldo quedar en 0."""
    origen, destino = crear_cuentas(cuentas_url, 1, 50)[0], crear_cuentas(cuentas_url, 1, 0)[0]
    barrera = threading.Barrier(n)
    codigos = Counter()
    lock = threading.Lock()

    def enviar(k):
        barrera.wait()
        st, _, _ = http("POST", f"{url}/transferencias", {"origenId": origen, "destinoId": destino, "monto": 1},
                        {"Idempotency-Key": f"carrera-{run}-{k}"})
        with lock:
            codigos[str(st)] += 1

    with ThreadPoolExecutor(max_workers=n) as ex:
        list(ex.map(enviar, range(n)))
    time.sleep(3)
    s = saldos(cuentas_url, [origen, destino])
    ok = codigos.get("201", 0) == 50 and s[origen] == 0 and s[destino] == 50
    print(f"Carrera: {n} transferencias de 1 contra una cuenta con saldo 50")
    print(f"  codigos HTTP: {dict(sorted(codigos.items()))}")
    print(f"  saldo final origen {s[origen]} | destino {s[destino]}")
    print("RESULTADO:", "OK, pasan exactamente 50 y el saldo nunca queda negativo" if ok else "REVISAR")
    return 0 if ok else 1


def main():
    ap = argparse.ArgumentParser(description="Prueba de carga NubeTransfer")
    ap.add_argument("--url", required=True, help="Base para /transferencias (gateway o http://localhost:8082)")
    ap.add_argument("--cuentas-url", help="Base para /cuentas (por defecto la misma --url)")
    ap.add_argument("--rafagas", default="50,100,250,500,1000", help="Tamanos de rafaga separados por coma")
    ap.add_argument("--cuentas", type=int, default=20, help="Cuentas de prueba a crear")
    ap.add_argument("--duplicados", type=float, default=0.10, help="Fraccion de duplicados por rafaga (0.10 = 10%%)")
    ap.add_argument("--carrera", type=int, default=0,
                    help="Prueba de carrera: una cuenta con saldo 50 recibe N transferencias de 1 al mismo tiempo")
    ap.add_argument("--espera", type=int, default=20, help="Segundos maximos para que terminen transferencias pendientes")
    a = ap.parse_args()
    cuentas_url = a.cuentas_url or a.url
    run = str(int(time.time()))
    if a.carrera:
        sys.exit(carrera(a.url, cuentas_url, a.carrera, run))

    print(f"Creando {a.cuentas} cuentas de prueba con 1.000.000 cada una...")
    ids = crear_cuentas(cuentas_url, a.cuentas, 1_000_000)
    inicial = saldos(cuentas_url, ids)
    total_inicial = sum(inicial.values())
    print(f"Cuentas {ids[0]}..{ids[-1]}  suma inicial = {total_inicial:,.2f}\n")

    resumen = []
    for nr, n in enumerate(int(x) for x in a.rafagas.split(",")):
        resultados, dur, n_dup = rafaga(a.url, ids, n, run, nr, a.duplicados)
        codigos = Counter(str(r[1]) for r in resultados)
        lat = [r[2] for r in resultados]
        # duplicados: misma clave -> mismo id de transferencia
        por_clave = {}
        dup_mal = 0
        for key, st, _, tid in resultados:
            if tid and st in (200, 201, 202):
                if key in por_clave and por_clave[key] != tid:
                    dup_mal += 1
                por_clave.setdefault(key, tid)
        # esperar a que terminen las transferencias que quedaron pendientes y verificar el dinero
        fin = time.time() + a.espera
        while True:  # una transferencia DEBITADA aun sin credito descuadra por un momento: se espera
            s = saldos(cuentas_url, ids)
            if (s is not None and sum(s.values()) == total_inicial) or time.time() > fin:
                break
            time.sleep(2)
        if s is None:
            cuadra, negativos, suma = False, "?", None
        else:
            suma = sum(s.values())
            cuadra = suma == total_inicial
            negativos = sum(1 for v in s.values() if v < 0)
        fila = {
            "rafaga": n, "enviadas": len(resultados), "duplicadas": n_dup, "duracion_s": round(dur, 2),
            "codigos": dict(sorted(codigos.items())),
            "p50_ms": round(percentil(lat, 50) * 1000), "p95_ms": round(percentil(lat, 95) * 1000),
            "max_ms": round(max(lat) * 1000), "dinero_cuadra": cuadra, "saldos_negativos": negativos,
            "duplicados_con_otro_id": dup_mal,
        }
        resumen.append(fila)
        print(f"Rafaga de {n} simultaneas (+{n_dup} duplicadas) en {dur:.1f}s")
        print(f"  codigos HTTP: {fila['codigos']}")
        print(f"  latencia p50 {fila['p50_ms']} ms | p95 {fila['p95_ms']} ms | max {fila['max_ms']} ms")
        print(f"  dinero cuadra: {'SI' if cuadra else 'NO'} (suma {suma}) | saldos negativos: {negativos} | "
              f"duplicados con otro id: {dup_mal}\n")
        time.sleep(3)

    print("Leyenda: 201 completada | 200 duplicado devuelto | 422 sin fondos | 429 rate limit del gateway | "
          "503 circuito abierto o servicio saturado | ERROR_RED sin respuesta")
    ok = all(f["dinero_cuadra"] and f["saldos_negativos"] == 0 and f["duplicados_con_otro_id"] == 0 for f in resumen)
    print("RESULTADO:", "OK, el dinero se conserva en todas las rafagas" if ok else "REVISAR: hubo descuadre o duplicado")
    with open(f"resultado-carga-{run}.json", "w") as fh:
        json.dump({"url": a.url, "cuentas": ids, "resumen": resumen}, fh, indent=2)
    print(f"Detalle guardado en resultado-carga-{run}.json")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
