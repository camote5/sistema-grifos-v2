# Variables de las pruebas en la demo (se incluye con «source entorno.sh»). Las claves salen de archivos locales con
# permiso 600; aquí no se escribe ninguna.
export DOMINIO="camo-system-product-name.tail89e92f.ts.net"
export ADMIN_E01_USUARIO="$(cat ~/.config/grifo-demo/usuario-admin)" ADMIN_E01_CLAVE="$(cat ~/.config/grifo-demo/clave-admin)"
export ADMIN_E02_USUARIO="testmanuel2" ADMIN_E02_CLAVE="$(cat ~/.config/grifo-demo/clave-admin-e02 2>/dev/null || echo 12345678)"
