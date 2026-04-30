#!/bin/bash

# ========================================
# SimpleAsk 一键启动/停止/重启脚本
# ========================================

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BACKEND_DIR="$SCRIPT_DIR/backend/simple-ask"
FRONTEND_DIR="$SCRIPT_DIR/frontend"
BACKEND_PORT=8080
FRONTEND_PORT=5173
LOGS_DIR="$SCRIPT_DIR/logs"

# 颜色输出
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

log_info()  { echo -e "${GREEN}[INFO]${NC}  $1"; }
log_warn()  { echo -e "${YELLOW}[WARN]${NC}  $1"; }
log_error() { echo -e "${RED}[ERROR]${NC} $1"; }

# --------------------------------------------------
# 停止指定端口上的进程
# --------------------------------------------------
kill_port() {
    local port=$1
    local name=$2
    local pids=$(lsof -ti :"$port" 2>/dev/null)

    if [ -n "$pids" ]; then
        echo "$pids" | xargs kill -9 2>/dev/null
        log_info "${name} (端口 $port) 已停止"
    else
        log_info "${name} (端口 $port) 未运行"
    fi
}

# --------------------------------------------------
# 停止所有服务
# --------------------------------------------------
stop() {
    log_info "正在停止所有服务..."
    kill_port $BACKEND_PORT "后端"
    kill_port $FRONTEND_PORT "前端"
}

# --------------------------------------------------
# 启动后端（后台运行）
# --------------------------------------------------
start_backend() {
    log_info "正在启动后端 (Spring Boot, 端口 $BACKEND_PORT)..."

    cd "$BACKEND_DIR" || { log_error "后端目录不存在: $BACKEND_DIR"; exit 1; }

    mkdir -p "$LOGS_DIR"
    nohup mvn spring-boot:run > "$LOGS_DIR/backend.log" 2>&1 &
    local pid=$!

    # 等待后端启动完成
    local waited=0
    while ! lsof -ti :$BACKEND_PORT >/dev/null 2>&1; do
        sleep 1
        waited=$((waited + 1))
        if [ $waited -gt 60 ]; then
            log_error "后端启动超时，请查看日志: $LOGS_DIR/backend.log"
            exit 1
        fi
    done

    log_info "后端启动成功 (PID: $pid, 耗时 ${waited}s)"
}

# --------------------------------------------------
# 启动前端（后台运行）
# --------------------------------------------------
start_frontend() {
    log_info "正在启动前端 (Vite, 端口 $FRONTEND_PORT)..."

    cd "$FRONTEND_DIR" || { log_error "前端目录不存在: $FRONTEND_DIR"; exit 1; }

    mkdir -p "$LOGS_DIR"
    nohup npm run dev > "$LOGS_DIR/frontend.log" 2>&1 &
    local pid=$!

    # 等待前端启动完成
    local waited=0
    while ! lsof -ti :$FRONTEND_PORT >/dev/null 2>&1; do
        sleep 1
        waited=$((waited + 1))
        if [ $waited -gt 30 ]; then
            log_error "前端启动超时，请查看日志: $LOGS_DIR/frontend.log"
            exit 1
        fi
    done

    log_info "前端启动成功 (PID: $pid, 耗时 ${waited}s)"
}

# --------------------------------------------------
# 启动所有服务
# --------------------------------------------------
start() {
    # 检查 Java 和 Node 环境
    if ! command -v mvn &>/dev/null; then
        log_error "未找到 mvn，请确认 Maven 已安装"
        exit 1
    fi
    if ! command -v node &>/dev/null; then
        log_error "未找到 node，请确认 Node.js 已安装"
        exit 1
    fi

    # 检查数据库
    if ! mysql -u root -e "SELECT 1" &>/dev/null; then
        log_warn "MySQL 连接失败，服务可能无法正常工作"
    fi

    # 检查前端依赖
    if [ ! -d "$FRONTEND_DIR/node_modules" ]; then
        log_info "安装前端依赖..."
        cd "$FRONTEND_DIR" && npm install
    fi

    start_backend
    start_frontend

    echo ""
    log_info "=========================="
    log_info "所有服务已就绪:"
    log_info "  前端: http://localhost:$FRONTEND_PORT"
    log_info "  后端: http://localhost:$BACKEND_PORT"
    log_info "=========================="
}

# --------------------------------------------------
# 查看服务状态
# --------------------------------------------------
status() {
    echo ""
    if lsof -ti :$BACKEND_PORT >/dev/null 2>&1; then
        echo -e "  后端 (:$BACKEND_PORT): ${GREEN}运行中${NC}"
    else
        echo -e "  后端 (:$BACKEND_PORT): ${RED}未运行${NC}"
    fi
    if lsof -ti :$FRONTEND_PORT >/dev/null 2>&1; then
        echo -e "  前端 (:$FRONTEND_PORT): ${GREEN}运行中${NC}"
    else
        echo -e "  前端 (:$FRONTEND_PORT): ${RED}未运行${NC}"
    fi
    echo ""
}

# --------------------------------------------------
# 查看日志
# --------------------------------------------------
logs() {
    local svc=${1:-all}
    case "$svc" in
        backend)
            tail -f "$LOGS_DIR/backend.log"
            ;;
        frontend)
            tail -f "$LOGS_DIR/frontend.log"
            ;;
        *)
            echo "用法: $0 logs {backend|frontend}"
            ;;
    esac
}

# --------------------------------------------------
# 入口
# --------------------------------------------------
show_help() {
    echo "用法: $0 {start|stop|restart|status|logs}"
    echo ""
    echo "  start    启动前后端服务"
    echo "  stop     停止前后端服务"
    echo "  restart  重启前后端服务"
    echo "  status   查看服务运行状态"
    echo "  logs     查看指定服务日志 (用法: $0 logs {backend|frontend})"
    echo ""
}

case "${1:-}" in
    start)
        start
        ;;
    stop)
        stop
        ;;
    restart)
        stop
        sleep 1
        start
        ;;
    status)
        status
        ;;
    logs)
        logs "${2:-all}"
        ;;
    *)
        show_help
        exit 1
        ;;
esac
