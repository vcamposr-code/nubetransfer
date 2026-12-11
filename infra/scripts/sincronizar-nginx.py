"""Genera nginx.local.conf (repo backend) y el bloque embebido en CloudFormation desde gateway/nginx.conf.
Uso: python3 infra/scripts/sincronizar-nginx.py gateway/nginx.conf gateway/nginx.local.conf infra/cloudformation/nubetransfer-infra.yaml"""
import re, sys
src, local_out, cfn = sys.argv[1:4]
s = open(src).read()
# 1) copia local
l = "# COPIA LOCAL generada desde gateway/nginx.conf (seguridad). Solo cambian los upstream (nombres de contenedor) y la IP admin.\n" + s
l = l.replace("        ADMIN_CIDR 1;", "        127.0.0.1/32  1;\n        172.16.0.0/12 1;   # solo local: red de Docker")
for svc, port in [("cuentas", 8081), ("transferencias", 8082), ("auditoria", 8083)]:
    l = l.replace(f"server APP_PRIVATE_IP:{port};", f"server {svc}-service:{port};")
assert "APP_PRIVATE_IP" not in l.split("\n", 12)[-1]
open(local_out, "w").write(l)
# 2) bloque embebido en la plantilla (heredoc NGINX dentro de !Sub)
assert "${" not in s, "nginx.conf no debe usar ${...} (choca con !Sub)"
e = s.replace("APP_PRIVATE_IP", "${AppIp}").replace("ADMIN_CIDR", "${AdminIp}")
body = "\n".join(("            " + x) if x.strip() else "" for x in e.rstrip("\n").split("\n"))
t = open(cfn).read()
pat = re.compile(r"(cat > /opt/gateway/nginx.conf <<'NGINX'\n)(.*?)(\n            NGINX\n)", re.S)
assert len(pat.findall(t)) == 1
t = pat.sub(lambda m: m.group(1) + body + m.group(3), t)
open(cfn, "w").write(t)
print("ok")
