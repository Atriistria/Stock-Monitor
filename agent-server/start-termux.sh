#!/data/data/com.termux/files/usr/bin/sh
set -eu

DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
JAR="$DIR/agent-server-all.jar"

if [ ! -f "$JAR" ]; then
    echo "[ERROR] 找不到 $JAR"
    exit 1
fi

if ! command -v java >/dev/null 2>&1; then
    echo "[ERROR] 未检测到 java，请先执行: pkg update && pkg install -y openjdk-17"
    exit 1
fi

# 可选唤醒锁：熄屏或切后台时减少系统冻结风险
if command -v termux-wake-lock >/dev/null 2>&1; then
    termux-wake-lock || true
fi

export AGENT_SERVER_HOST="${AGENT_SERVER_HOST:-127.0.0.1}"
export AGENT_SERVER_PORT="${AGENT_SERVER_PORT:-8080}"
export AGENT_DB_PATH="${AGENT_DB_PATH:-$DIR/data/agent_server}"

mkdir -p "$DIR/data"

echo "=========================================="
echo " StockMonitor Agent Server (Termux ARM64)"
echo " URL : http://${AGENT_SERVER_HOST}:${AGENT_SERVER_PORT}"
echo " DB  : ${AGENT_DB_PATH}"
if [ -n "${DEEPSEEK_API_KEY:-}" ]; then
    echo " Auto: 15:10 无人值守 AI 选股已就绪 (已检测到 DEEPSEEK_API_KEY)"
else
    echo " Auto: 盘中盯单撮合/盘后估值已就绪（如需 15:10 无人值守 AI 选股请先 export DEEPSEEK_API_KEY=...）"
fi
echo " 按 Ctrl+C 停止服务；请将 Termux 加入后台锁定并关闭省电限制"
echo "=========================================="

exec java -Xmx256m -Dfile.encoding=UTF-8 -jar "$JAR"
