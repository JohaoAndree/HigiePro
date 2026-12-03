#!/bin/sh
# Genera (solo si no existen) una CA local y un certificado TLS para localhost.
# Los archivos quedan en codigo/infra/proxy/certs (montado). Son de uso local y ficticios.
set -e
D=/etc/nginx/certs
if [ -f "$D/higiepro.crt" ] && [ -f "$D/higiepro.key" ] && [ -f "$D/higiepro-ca.crt" ]; then
  echo "[certificados] Certificados existentes reutilizados"
  exit 0
fi
echo "[certificados] Generando CA local y certificado para localhost/higiepro-proxy..."
mkdir -p "$D"
openssl req -x509 -newkey rsa:2048 -nodes -days 825 -sha256 \
  -subj "/CN=HigiePro Demo Local CA/O=HigiePro demo ficticia" \
  -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign,cRLSign" \
  -keyout "$D/higiepro-ca.key" -out "$D/higiepro-ca.crt" 2>/dev/null
openssl req -newkey rsa:2048 -nodes -sha256 -subj "/CN=localhost/O=HigiePro demo ficticia" \
  -keyout "$D/higiepro.key" -out "$D/higiepro.csr" 2>/dev/null
printf "subjectAltName=DNS:localhost,DNS:higiepro-proxy,IP:127.0.0.1\nbasicConstraints=CA:FALSE\nkeyUsage=critical,digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth\n" > "$D/ext.cnf"
openssl x509 -req -in "$D/higiepro.csr" -CA "$D/higiepro-ca.crt" -CAkey "$D/higiepro-ca.key" -CAcreateserial \
  -days 825 -sha256 -extfile "$D/ext.cnf" -out "$D/higiepro.crt" 2>/dev/null
rm -f "$D/higiepro.csr" "$D/ext.cnf" "$D/higiepro-ca.srl"
chmod 644 "$D/higiepro.crt" "$D/higiepro-ca.crt"
chmod 600 "$D/higiepro.key" "$D/higiepro-ca.key"
echo "[certificados] Listo: $D/higiepro.crt (CA: $D/higiepro-ca.crt)"
