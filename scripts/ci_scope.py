"""根据全部变更路径判断 CI 验证范围与 Qodana JVM 扫描模式。

采用保守白名单策略：仅对明确不影响后端/容器的路径降级范围，
零差异、未知路径或混合改动一律回退到完整检查，且本脚本保持纯标准库单文件，
便于工作流从受保护基线提交直接提取运行。
"""
import argparse
from pathlib import PurePosixPath
import subprocess
import sys

FRONTENDS = ("frontend/", "backend/life-takeout/public/frontend/")
FRONTEND_EXTENSIONS = {
    ".ts", ".tsx", ".mjs", ".cjs", ".js", ".css", ".html",
    ".svg", ".webp", ".png", ".mp3", ".json",
}
FRONTEND_NAMES = {".npmrc"}

DOC_ASSETS_PREFIX = "docs/"
DOC_ASSET_EXTENSIONS = {".md", ".svg", ".png", ".webp"}
ISSUE_TEMPLATE_PREFIX = ".github/ISSUE_TEMPLATE/"
ISSUE_TEMPLATE_EXTENSIONS = {".md", ".yml", ".yaml"}

# 根目录双语更新日志被 review-web 构建与单测直接解析，归入前端范围而非纯文档。
FRONTEND_DOCS = {"CHANGELOG.md", "CHANGELOG.zh-CN.md"}

# 仅影响文档、对外导出审核清单或外卖变更日志的路径，走秒级轻量校验即可。
DOC_EXACT_FILES = {
    ".github/PULL_REQUEST_TEMPLATE.md",
    "backend/life-takeout/CHANGELOG.md",
    "backend/life-takeout/public/CHANGELOG.md",
    "backend/life-takeout/scripts/changes.txt",
    "backend/life-takeout/public/scripts/changes.txt",
    "backend/life-takeout/scripts/public-sync.json",
    "publication/reviewed.sha256",
    "publication/sync.py",
    "publication/test_sync.py",
}


def is_doc_path(path):
    """判断是否属于不影响构建产物、仅需文档/同步轻量校验的路径。"""
    if path in FRONTEND_DOCS or path.startswith(".github/workflows/"):
        return False
    if path in DOC_EXACT_FILES:
        return True
    suffix = PurePosixPath(path).suffix.lower()
    if path.startswith(DOC_ASSETS_PREFIX) and suffix in DOC_ASSET_EXTENSIONS:
        return True
    if path.startswith(ISSUE_TEMPLATE_PREFIX) and suffix in ISSUE_TEMPLATE_EXTENSIONS:
        return True
    return suffix == ".md"


def is_frontend_path(path):
    """判断是否属于仅影响前端单测与静态构建的路径。"""
    if path in FRONTEND_DOCS:
        return True
    if not path.startswith(FRONTENDS):
        return False
    pure = PurePosixPath(path)
    return pure.name in FRONTEND_NAMES or pure.suffix.lower() in FRONTEND_EXTENSIONS


def classify(paths):
    """返回 (demo_scope, qodana_mode)。

    demo_scope:
      - docs: 仅文档/架构图/社区规范/导出清单变更，只跑秒级 Python 校验
      - frontend: 仅前端或前端+文档变更，跳过后端/MySQL/Redis/Docker 演练
      - full: 后端、SQL、部署、CI、零差异或未知路径，跑完整验证
    qodana_mode:
      - skip: 不涉及 JVM/Maven/Qodana 配置，无需启动 Qodana
      - incremental: PR 增量 JVM 扫描
      - full: 零差异或未知基线，回退全量扫描
    """
    if not paths:
        return "full", "full"
    if all(is_doc_path(path) for path in paths):
        return "docs", "skip"
    if all(is_doc_path(path) or is_frontend_path(path) for path in paths):
        return "frontend", "skip"
    return "full", "incremental"


def changes(base, head="HEAD", *, two_dot=False):
    """列出变更文件路径；保留重命名旧路径，避免移出后端的文件漏检。"""
    if not base or set(base) == {"0"}:
        return []
    spec = f"{base}..{head}" if two_dot else f"{base}...{head}"
    raw = subprocess.check_output(
        ["git", "diff", "--no-renames", "--name-only", "-z", spec, "--"]
    )
    return [name.decode("utf-8", "surrogateescape") for name in raw.split(b"\0") if name]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", help="比较基准提交 SHA")
    parser.add_argument("head", nargs="?", default="HEAD", help="目标提交 SHA，默认 HEAD")
    parser.add_argument("--two-dot", action="store_true", help="使用 base..head 范围（用于 push 事件）")
    args = parser.parse_args()
    demo, qodana = classify(changes(args.base, args.head, two_dot=args.two_dot))
    print(f"demo={demo}")
    print(f"qodana={qodana}")


if __name__ == "__main__":
    main()
