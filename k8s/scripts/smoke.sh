#!/usr/bin/env bash
# End-to-end smoke test THROUGH THE GATEWAY (exactly the path a browser takes):
#   1. GET /                      -> the React app's index.html
#   2. POST /api/v1/customers     -> sign up (amigoscode-api), JWT in the Authorization header
#   3. POST /api/v1/auth/login    -> log in, read our customer id
#   4. GET /api/v1/notifications/customers/{id} until the WELCOME notification shows up
#      (api -> outbox table -> Kafka customer.events -> notification-service -> its database)
#
#   k8s/scripts/smoke.sh
#   GATEWAY_URL=http://localhost:8800 k8s/scripts/smoke.sh
# Needs curl and jq.
set -euo pipefail
source "$(dirname "$0")/env.sh"

base="$GATEWAY_URL"
email="smoke-$(date +%s)-$RANDOM@amigoscode.com"
password="password123"
timeout="${SMOKE_TIMEOUT:-60}"

step() { printf '\033[1m%s\033[0m\n' "$*"; }
fail() { printf '\033[31mFAIL: %s\033[0m\n' "$*" >&2; exit 1; }

step "1. React app at $base/"
curl -fsS "$base/" | grep -qi '<div id="root">' || fail "no React index.html at $base/"
echo "   ok"

step "2. sign up $email"
headers="$(curl -fsS -D - -o /dev/null -X POST "$base/api/v1/customers" \
  -H 'Content-Type: application/json' \
  -d "$(jq -nc --arg e "$email" --arg p "$password" '{name:"Smoke Test",email:$e,password:$p,age:30,gender:"MALE"}')")" \
  || fail "sign-up request failed"
grep -qi '^authorization:' <<<"$headers" || fail "no Authorization header in the sign-up response"
echo "   ok (JWT received)"

step "3. log in"
login="$(curl -fsS -X POST "$base/api/v1/auth/login" -H 'Content-Type: application/json' \
  -d "$(jq -nc --arg u "$email" --arg p "$password" '{username:$u,password:$p}')")" || fail "login failed"
token="$(jq -r '.token' <<<"$login")"
id="$(jq -r '.customerDTO.id' <<<"$login")"
[[ -n "$token" && "$token" != null ]] || fail "no token in the login response"
echo "   ok (customer id $id)"

step "4. waiting up to ${timeout}s for the WELCOME notification"
start=$SECONDS
while (( SECONDS - start < timeout )); do
  body="$(curl -fsS "$base/api/v1/notifications/customers/$id" -H "Authorization: Bearer $token" || true)"
  if [[ -n "$body" ]] && jq -e 'map(select(.type == "WELCOME")) | length > 0' <<<"$body" >/dev/null 2>&1; then
    echo "   ok after $((SECONDS - start))s: $(jq -c '.[0] | {type, subject, recipientEmail}' <<<"$body")"
    printf '\033[32mSMOKE TEST PASSED\033[0m\n'
    exit 0
  fi
  sleep 1
done
fail "no WELCOME notification for customer $id after ${timeout}s"
