#!/usr/bin/env bash
# Živa proba G5: headless Claude Code u klonu bez i s harness/.venv.
set -u
SP=/private/tmp/claude-501/s/488016064059/scratchpad
for dir in $(cat "$SP/g5-paths.txt"); do
  name=$(basename "$dir")
  echo "=== $name"
  (
    cd "$dir" || exit 1
    env -u ANTHROPIC_API_KEY -u ANTHROPIC_AUTH_TOKEN -u CLAUDECODE -u CLAUDE_CODE_ENTRYPOINT \
      CLAUDE_PROJECT_DIR="$dir" \
      claude -p "Pročitaj datoteku README.md alatom Read i napiši samo njen prvi redak. Ako alat bude odbijen, prenesi točan razlog odbijanja." \
        --model claude-haiku-5-5 --output-format json --max-budget-usd 0.30 \
        --setting-sources project --strict-mcp-config --mcp-config '{"mcpServers":{}}' \
        --permission-mode default \
      > "$SP/$name.json" 2> "$SP/$name.stderr"
    echo "exit $?"
  )
  python3 - "$SP/$name.json" <<'EOF'
import json, sys
try:
    d = json.load(open(sys.argv[1]))
except Exception as e:
    print("nije JSON:", e); sys.exit()
print("is_error:", d.get("is_error"), "| cost:", d.get("total_cost_usd"), "| turns:", d.get("num_turns"))
print("result:", (d.get("result") or "")[:700])
print("permission_denials:", json.dumps(d.get("permission_denials"), ensure_ascii=False)[:500])
EOF
  echo "stderr:"; head -c 600 "$SP/$name.stderr"; echo
done
