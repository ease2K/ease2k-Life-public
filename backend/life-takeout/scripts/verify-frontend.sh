#!/usr/bin/env bash
# 管理端没有独立类型检查入口，顾客端分别检查类型及 H5打包。
set -euo pipefail
cd "$(dirname "$0")/.."
# 快照自带外卖双端，Life 使用上级三端工作区。
workspace=frontend
if [[ ! -f "$workspace/package.json" ]]; then workspace=../../frontend; fi
npm --prefix "$workspace" test
npm --prefix "$workspace" run build:admin
npm --prefix "$workspace" run build:customer
