#!/usr/bin/env bash
set -euo pipefail
base=${BASE_URL:-http://127.0.0.1:8080}
scratch=$(mktemp -d)
applicant=
item=
cleanup() {
    if [[ -n "$item" ]]; then curl -sS -X DELETE "$base/api/lost-items/$item" >/dev/null || true; fi
    if [[ -n "$applicant" ]]; then curl -sS -X DELETE "$base/api/applicants/$applicant" >/dev/null || true; fi
    rm -f "$scratch/body" "$scratch/headers"
    rmdir "$scratch"
}
trap cleanup EXIT

call() {
    local expect=$1 method=$2 path=$3 status
    shift 3
    status=$(curl -sS --max-time 10 -D "$scratch/headers" -o "$scratch/body" -w '%{http_code}' \
        -X "$method" "$base$path" "$@")
    if [[ "$status" != "$expect" ]]; then
        printf '[FAIL] %s %s: %s (ожидался %s)\n' "$method" "$path" "$status" "$expect"
        cat "$scratch/body"
        exit 1
    fi
    printf '[OK] %s %s → %s\n' "$method" "$path" "$status"
}

json_id() { sed -nE 's/.*"id":[[:space:]]*([0-9]+).*/\1/p' "$scratch/body"; }
json=(-H 'Content-Type: application/json')
curl -fsS --retry 20 --retry-all-errors --retry-delay 2 "$base/health"
printf '\n'
call 200 GET /health/applicants
call 200 GET /health/notify
call 201 POST /api/applicants "${json[@]}" -d '{"fullName":"Тестовый заявитель","phone":"+70000000000"}'
applicant=$(json_id)
[[ -n "$applicant" ]]
call 200 GET "/api/applicants/$applicant"
call 200 PUT "/api/applicants/$applicant" "${json[@]}" -d '{"fullName":"Проверка обновления","phone":"+70000000001"}'
call 201 POST /api/lost-items "${json[@]}" -d "{\"applicantId\":$applicant,\"item\":\"Тестовая вещь\",\"place\":\"Парк\",\"daysAgo\":2,\"found\":false}"
item=$(json_id)
[[ -n "$item" ]]
call 200 GET "/api/lost-items/$item"
call 200 PUT "/api/lost-items/$item" "${json[@]}" -d "{\"applicantId\":$applicant,\"item\":\"Тестовая вещь\",\"place\":\"Парк\",\"daysAgo\":2,\"found\":true}"
call 200 GET /api/lost-items
grep -qi '^X-Cache: MISS' "$scratch/headers"
call 200 GET /api/lost-items
grep -qi '^X-Cache: HIT' "$scratch/headers"
printf '[OK] Redis MISS → HIT\n'
call 200 GET /api/notifications
grep -q "#$item " "$scratch/body"
call 404 GET /admin
call 204 DELETE "/api/lost-items/$item"
item=
sleep 1
call 204 DELETE "/api/applicants/$applicant"
applicant=

upstreams=$(
    for attempt in 1 2 3 4 5 6; do
        curl -fsS -D - -o /dev/null "$base/health/lost-items"
    done | awk 'tolower($1)=="x-upstream:" {gsub(/\r/,"",$2);print $2}' | sort -u
)
[[ $(printf '%s\n' "$upstreams" | grep -c .) -eq 2 ]]
printf '[OK] Две реплики: %s\n' "$upstreams"
curl -fsS -D - -o /dev/null "$base/health" > "$scratch/headers"
if grep -qi '^Server: nginx/' "$scratch/headers"; then exit 1; fi
codes=$(for ((index=0; index<30; index++)); do
    curl -sS -o /dev/null -w '%{http_code}\n' "$base/api/lost-items"
done)
grep -qx 429 <<< "$codes"
printf '[OK] Шлюз скрывает версию nginx и ограничивает запросы\n'
