#!/bin/sh
set -eu
cd "$(dirname "$0")"

case ${1:-up} in
    down) exec docker compose down ;;
    up|check) ;;
    *) echo "Usage: sh run-local.sh [up|check|down]" >&2; exit 2 ;;
esac

docker compose version >/dev/null
if [ ! -e .env ]; then
    umask 077
    # Generate exactly 32 bytes per key, including Base64 padding.
    secret() { head -c 32 /dev/urandom | base64; }
    (
        set -C
        sed -e "s|^DB_PASSWORD=.*|DB_PASSWORD=$(secret)|" \
            -e "s|^JWT_SECRET=.*|JWT_SECRET=$(secret)|" \
            -e "s|^EMAIL_OTP_SECRET=.*|EMAIL_OTP_SECRET=$(secret)|" \
            -e "s|^PSP_WEBHOOK_SECRET=.*|PSP_WEBHOOK_SECRET=$(secret)|" \
            .env.docker.example > .env
    )
    echo "Created .env for local use."
fi
if grep -Eq '^(DB_PASSWORD|JWT_SECRET|EMAIL_OTP_SECRET|PSP_WEBHOOK_SECRET)=(CHANGE_ME|REPLACE_WITH_)' .env; then
    echo "Replace the placeholder credentials in .env first." >&2
    exit 1
fi
docker compose config --quiet
if [ "${1:-up}" = check ]; then
    echo "Compose configuration OK."
    exit 0
fi
command -v curl >/dev/null || { echo "Install curl first." >&2; exit 1; }
docker compose up -d --build
api=$(docker compose port nginx 80)
echo "Waiting for http://$api/api/health"
for attempt in $(seq 1 90); do
    if curl -fs --max-time 2 "http://$api/api/health" >/dev/null; then
        echo "API ready at http://$api/api/health"
        echo "Mailpit at http://$(docker compose port mailpit 8025)"
        exit 0
    fi
    sleep 2
done
echo "API did not become ready. Run docker compose logs backend nginx" >&2
exit 1
