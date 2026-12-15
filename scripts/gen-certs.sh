#!/usr/bin/env bash
# Generates a throw-away dev CA and a server certificate for the speech stub (SAN = localhost).
# The app trusts certs/ca.crt via SPEECH_CA_CERT_PATH; the stub serves certs/server.crt.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p certs && cd certs

openssl genrsa -out ca.key 4096
openssl req -x509 -new -nodes -key ca.key -sha256 -days 365 \
  -subj "/CN=DataVoice Dev CA" \
  -addext "basicConstraints=critical,CA:TRUE" \
  -addext "keyUsage=critical,keyCertSign,cRLSign" \
  -out ca.crt

openssl genrsa -out server.key 2048
openssl req -new -key server.key -subj "/CN=localhost" -out server.csr
cat > server.ext <<EXT
subjectAltName=DNS:localhost
basicConstraints=CA:FALSE
keyUsage=digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
EXT
openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial \
  -out server.crt -days 365 -sha256 -extfile server.ext
rm -f server.csr server.ext ca.srl
chmod 600 ca.key server.key
echo "Created certs/ca.crt (trust this), certs/server.crt + server.key (stub)."
