# nginx de la demo con los dos fronts React ya compilados: panel (front/panel) y terminal (front/terminal).
# Contexto: codigo/ (la raíz del repo). Dockerfile.dockerignore deja pasar solo front/.
# Si a la rama le falta alguno de los dos, en su lugar se sirve el aviso "renovando el panel".
# La configuración (nginx.conf y plantillas) se monta desde el equipo: cambiarla no exige reconstruir.

FROM node:26.13.1-alpine AS panel
# Node 26 ya no trae corepack: pnpm se instala fijo, la misma versión que pide front/package.json.
RUN npm install -g --no-fund --no-audit pnpm@12.21.0
WORKDIR /fuente
COPY . .
ENV AVISO='<!doctype html><html lang="es"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Sistema de Grifos</title><body style="font-family:system-ui,sans-serif;max-width:32rem;margin:15vh auto;padding:0 1rem;color:#111"><h1>Sistema de Grifos</h1><p>Estamos renovando el panel web. La API y la app móvil siguen funcionando.</p></body></html>'
# Compila el panel y, si la rama ya la tiene, la terminal. Lo que falte se reemplaza por el aviso.
RUN --mount=type=cache,target=/root/.local/share/pnpm/store \
    set -eu; \
    mkdir -p /dist/panel /dist/terminal; \
    if [ -f front/package.json ]; then \
        cd front && pnpm install --frozen-lockfile && \
        pnpm --filter @grifo/panel build && cp -r panel/dist/. /dist/panel/ && \
        if [ -f terminal/package.json ]; then \
            pnpm --filter @grifo/terminal build && cp -r terminal/dist/. /dist/terminal/; \
        fi; \
    fi; \
    for d in panel terminal; do \
        [ -f /dist/$d/index.html ] || printf '%s' "$AVISO" > /dist/$d/index.html; \
    done

FROM nginxinc/nginx-unprivileged:stable-alpine
COPY --from=panel /dist/panel /usr/share/nginx/panel
COPY --from=panel /dist/terminal /usr/share/nginx/terminal
