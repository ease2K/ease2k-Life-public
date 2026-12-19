"""仅在本机 Life 独立外卖库首次创建平台管理员。"""
from add_merchant import bootstrap_platform
from life import STATE, config

if __name__ == "__main__":
    print("平台账号登录资料保存在", bootstrap_platform(config(), STATE))
