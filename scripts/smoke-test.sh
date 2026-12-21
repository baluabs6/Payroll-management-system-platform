#!/usr/bin/env bash
# End-to-end check of the backend through the gateway, no UI needed. Requires the dev profile (demo users E1001-E1010).
# Usage: scripts/smoke-test.sh [period]      e.g. scripts/smoke-test.sh 2026-11
set -euo pipefail
GW="${GATEWAY_URL:-http://localhost:8080}"
PERIOD="${1:-$(date +%Y-%m)}"
json() { python3 -c "import sys,json; d=json.load(sys.stdin); print($1)"; }
token() { curl -fsS -X POST "$GW/dev/token" -H 'Content-Type: application/json' -d "{\"username\":\"$1\"}" | json "d['access_token']"; }

ADMIN=$(token admin); EMP=$(token employee1)
auth() { echo "Authorization: Bearer $1"; }

echo "1. employees";      curl -fsS "$GW/api/employees/search?size=3" -H "$(auth "$ADMIN")" | json "str(d['totalElements'])+' employees'"
echo "2. dry run $PERIOD"; curl -fsS -X POST "$GW/api/payroll/run?period=$PERIOD&dryRun=true" -H "$(auth "$ADMIN")" | json "str(d['total'])+' would be processed, net '+str(d['totalNet'])"
echo "3. run";            RUN=$(curl -fsS -X POST "$GW/api/payroll/run?period=$PERIOD" -H "$(auth "$ADMIN")"); echo "$RUN" | json "d['status']+', created '+str(d['created'])+', skipped '+str(d['skipped'])"
RUN_ID=$(echo "$RUN" | json "d['runId']")
echo "4. approve";        curl -fsS -X POST "$GW/api/payroll/runs/$RUN_ID/approve" -H "$(auth "$ADMIN")" | json "d['status']" || echo "   (approve was refused: maker-checker needs a different approver)"
echo "5. own payslips";   curl -fsS "$GW/api/payroll/payslips/E1001" -H "$(auth "$EMP")" | json "str(len(d))+' payslip(s), latest net '+str(d[0]['netPay']) if d else 'none'"
echo "6. pdf";            curl -fsS "$GW/api/payroll/payslips/E1001/$PERIOD/pdf" -H "$(auth "$EMP")" -o /tmp/payslip-smoke.pdf && file /tmp/payslip-smoke.pdf
echo "7. other's payslip must be refused"; code=$(curl -s -o /dev/null -w '%{http_code}' "$GW/api/payroll/payslips/E1002" -H "$(auth "$EMP")"); echo "   HTTP $code (expected 403)"
echo "8. assistant";      curl -fsS -X POST "$GW/api/ai/ask" -H "$(auth "$EMP")" -H 'Content-Type: application/json' -d '{"employeeCode":"E1001","question":"Explain my latest payslip"}' | json "d['answer'][:160]"
echo "done"
