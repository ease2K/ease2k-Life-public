"""为已存在的本地 Life 点评商铺开通外卖，已有商户和账号均不可覆盖。"""
import argparse
import os
import re
import secrets
import subprocess

from life import STATE, config


def mysql(values, sql, review=False):
    # 固定本机和专用库，两个账号按职责分别读取门店和写入外卖。
    name = "ease2k_life_review" if review else "ease2k_life_takeout"
    user = values.get("MYSQL_USER", "root") if review else values["EASE2K_DATASOURCE_USERNAME"]
    password = values["MYSQL_PASSWORD" if review else "EASE2K_DB_PASSWORD"]
    result = subprocess.run(["mysql", "--no-defaults", "-h127.0.0.1", "-P3306", "-u" + user,
                             "--default-character-set=utf8mb4", "-NB", name],
                            input=sql, text=True, capture_output=True,
                            env=dict(os.environ, MYSQL_PWD=password))
    if result.returncode:
        raise SystemExit("未能完成数据库操作，请检查 Life 库、商铺编号和员工账号是否已占用。")
    return result.stdout.strip()


def credentials(username, directory, filename, label):
    """只向权限为 600 的本机文件写入一次初始密码，数据库仅接收哈希。"""
    password = "M4!" + secrets.token_urlsafe(20) + "z"
    result = subprocess.run(["htpasswd", "-niBC", "10", username], input=password + "\n",
                            capture_output=True, text=True, check=True)
    hashed = result.stdout.strip().split(":")[1]
    if not re.fullmatch(r"[$]2[aby][$]10[$][a-zA-Z0-9./]{53}", hashed):
        raise SystemExit("无法生成员工密码。")
    directory.mkdir(mode=0o700, exist_ok=True)
    output = directory / filename
    # 独占创建文件，连接中断时也能找回可能已经生效的初始密码。
    with open(output, "x", opener=lambda path, flags: os.open(path, flags, 0o600)) as dest:
        dest.write(f"Life {label}\n账号 {username}\n密码 {password}\n")
    return output, hashed


def bootstrap_platform(values, directory):
    """仅供本地首次初始化，不覆盖已有账号，也不提升任何同名员工的权限。"""
    if mysql(values, "SELECT COUNT(*) FROM life_employee WHERE username='life_platform' OR permission_mask=32") != "0":
        raise SystemExit("平台账号已存在或账号名被占用，未修改任何账号。")
    output, hashed = credentials("life_platform", directory, "platform-admin.txt", "本地平台管理员")
    # 复用现有员工登录和密码修改流程。25 仅满足原表的外键要求，不授予该店权限。
    mysql(values, f"""
        SET @life_shop=25;
        INSERT INTO employee(username,name,password,phone,sex,id_number,status,permission_mask)
        VALUES('life_platform','平台管理员','{hashed}','00000000000','0','000000000000000000',1,32);
    """)
    return output


def register(shop_id, username, values, directory):
    if not 0 < shop_id < 10**18 or not re.fullmatch(r"[a-zA-Z][a-zA-Z0-9_]{3,31}", username):
        raise SystemExit("商铺编号应为正整数，账号须为字母开头的 4 至 32 位字母、数字或下划线。")
    if username.lower() == "admin":
        raise SystemExit("不能使用内置管理员账号。")
    # 以十六进制传递数据库原始文本，避免把门店名称和地址拼成可执行 SQL。
    row = mysql(values, f"SELECT HEX(name),HEX(address) FROM tb_shop WHERE id={shop_id}", review=True)
    if not re.fullmatch(r"[0-9A-F]+\t[0-9A-F]+", row):
        raise SystemExit("未找到完整的点评商铺信息。")
    name, address = row.split()
    output, hashed = credentials(username, directory, f"merchant-{shop_id}.txt", f"本地商户 {shop_id}")
    mysql(values, f"""
        SET @life_shop={shop_id};
        START TRANSACTION;
        INSERT INTO life_merchant(shop_id,name,address) VALUES({shop_id},0x{name},0x{address});
        INSERT INTO employee(username,name,password,phone,sex,id_number,status,permission_mask)
        VALUES('{username}','门店负责人','{hashed}','00000000000','0','000000000000000000',1,95);
        COMMIT;
    """)
    return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("shop_id", type=int)
    parser.add_argument("username")
    args = parser.parse_args()
    print("已开通，登录资料保存在", register(args.shop_id, args.username, config(), STATE))
