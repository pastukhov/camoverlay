#!/usr/bin/env bash
set -euo pipefail
filter="$(dirname "$0")/../../.github/codex-review.jq"
check() {
  local expected=$1
  local result
  result=$(jq -n --argjson author "$2" --arg commit "$3" --arg status "$4" --argjson findings "$5" '
    {code_review:{commit_sha:$commit,status:$status,has_any_findings:$findings,has_unresolved_findings:false}}
    | [[], [{id:1,user:{type:"Bot",id:$author},body:("<!-- codex-pull-request-review-summary -->\n<!-- codex-review-state:v1 "+tojson+" -->")}]]' |
    jq -er --arg sha head -f "$filter")
  [[ $result == "$expected" ]]
}
check clean 199175422 head completed false
check waiting 199175422 old completed false
check waiting 123 head completed false
check waiting 199175422 head pending false
check blocked 199175422 head completed true
check blocked 199175422 head completed null
