import { MerchantRegistration } from "../../components/merchant/MerchantRegistration";
import { useState, useEffect, useRef } from "react";
import { useNavigate, useLocation } from "react-router-dom";
import { useMutation } from "@tanstack/react-query";
import { Eye, EyeOff } from "lucide-react";
import { session, openTakeout, notify, request } from "../../api";

// 与后端按 Unicode 码点和 UTF-8 字节分别检查长度，只记录各项是否满足。
function passwordRules(password: string) {
  return [
    ["至少 8 个字符", Array.from(password).length >= 8],
    ["最多 72 个 UTF-8 字节", new TextEncoder().encode(password).length <= 72],
    ["大写字母 A–Z", /[A-Z]/.test(password)],
    ["小写字母 a–z", /[a-z]/.test(password)],
    ["数字 0–9", /[0-9]/.test(password)],
    ["特殊符号（如 !@#，空格不计）", /[\p{P}\p{S}]/u.test(password)],
  ] as const;
}

// 只保留规则和比对结果，确认密码留在无 name 的输入框中，不随 FormData 提交。
export function checkNewPassword(password: string, confirmation: string) {
  const rules = passwordRules(password);
  const mismatch = confirmation !== "" && password !== confirmation;
  return {
    rules,
    mismatch,
    ready: confirmation !== "" && !mismatch && rules.every(([, met]) => met),
  };
}

export function Login() {
  const state = useLocation().state;
  const [mode, setMode] = useState<"code" | "password" | "reset">(
    state?.resetPassword ? "reset" : "code",
  );
  const [validation, setValidation] = useState(() => checkNewPassword("", ""));
  const { rules, mismatch, ready } = validation;
  const [visible, setVisible] = useState(false);
  const password = useRef<HTMLInputElement>(null);
  const confirmation = useRef<HTMLInputElement>(null);
  function validatePasswords() {
    const result = checkNewPassword(
      password.current?.value ?? "",
      confirmation.current?.value ?? "",
    );
    setValidation(result);
    return result.ready;
  }
  const resetting = mode === "reset";
  const [email, edit] = useState(""),
    [left, count] = useState(0),
    [verificationCode, setVerificationCode] = useState(""),
    [codeFocused, setCodeFocused] = useState(false);
  const codeField = useRef<HTMLInputElement>(null);
  const go = useNavigate(),
    from = state?.from;
  // 邮箱验证码限频与后端保持一致。
  useEffect(() => {
    if (!left) return;
    const t = setTimeout(() => count(left - 1), 1000);
    return () => clearTimeout(t);
  }, [left]);
  const code = useMutation({
    mutationFn: () => request("/user/code", { email: email.trim() }, "POST"),
    onSuccess: () => {
      count(60);
      notify("验证码已发送");
    },
    onError: (e) => notify(e.message),
  });
  // 密码设置不签发令牌，从账户设置进入时保留当前登录。
  const savePassword = useMutation({
    mutationFn: (data: FormData) =>
      request("/user/password", undefined, "POST", Object.fromEntries(data)),
    onSuccess: () => {
      notify("密码已保存");
      if (state?.resetPassword) go("/settings", { replace: true });
      else setMode("password");
    },
    onError: (e) => notify(e.message),
  });
  const login = useMutation({
    mutationFn: (data: FormData) =>
      request<string>(
        "/user/login",
        undefined,
        "POST",
        Object.fromEntries(data),
      ),
    onSuccess: async (token) => {
      session(token);
      // 只有从在线点餐主动进入登录的用户才继续跳转，普通登录保留原去向。
      const shopId = state?.takeoutShopId;
      if (Number.isSafeInteger(shopId) && shopId > 0) {
        try {
          await openTakeout(shopId, true);
        } catch (error) {
          notify(error instanceof Error ? error.message : "暂时无法进入点餐");
          go("/shops/" + shopId, { replace: true });
        }
        return;
      }
      if (state?.back) {
        go(-1);
        return;
      }
      go(
        ["/publish", "/profile", "/settings", "/?tab=following"].includes(from)
          ? from
          : "/profile",
        // 仅向固定的笔记编辑页转交门店，保留原有跳转白名单。
        { replace: true, state: from === "/publish" ? { postShop: state?.postShop } : undefined },
      );
    },
    onError: (e) => notify(e.message),
  });
  const busy = login.isPending || savePassword.isPending || code.isPending;
  return (
    <form
      className="form login"
      onSubmit={(e) => {
        e.preventDefault();
        const data = new FormData(e.currentTarget);
        if (resetting) {
          // 提交时重新读取两次输入，兼容密码管理器自动填充后再次修改的情况。
          if (!busy && validatePasswords()) savePassword.mutate(data);
        } else login.mutate(data);
      }}
    >
      <h1 className="row">
        <img width="48" src="/favicon.svg" alt="" />
        {resetting ? "设置或重置密码" : "登录 ease2k Life"}
      </h1>
      {!resetting && (
        <div className="row login-method">
          {(["code", "password"] as const).map((tab) => (
            <button
              key={tab}
              type="button"
              disabled={busy}
              aria-pressed={mode === tab}
              className={mode === tab ? "pill link" : "pill"}
              onClick={() => setMode(tab)}
            >
              {tab === "code" ? "验证码登录" : "密码登录"}
            </button>
          ))}
        </div>
      )}
      <label>
        邮箱
        <input
          type="email"
          autoComplete="email"
          name="email"
          required
          value={email}
          onChange={(e) => edit(e.target.value)}
        />
      </label>
      {mode !== "password" && (
        <label>
          验证码
          <span className="row otp-row">
            <span className={"otp-input" + (codeFocused ? " focused" : "")} onClick={() => codeField.current?.focus()}>
              <span className="otp-slots" aria-hidden="true">
                {Array.from({ length: 6 }, (_, index) => <span className="otp-slot" key={index}>
                  {verificationCode[index] || (codeFocused && index === verificationCode.length ? <i /> : "")}
                </span>)}
              </span>
              {/* 保留单个原生输入框，兼容系统验证码自动填充和整段粘贴。 */}
              <input
                ref={codeField}
                className="otp-native-input"
                name="code"
                inputMode="numeric"
                autoComplete="one-time-code"
                pattern="[0-9]{6}"
                maxLength={6}
                required
                aria-label="六位邮箱验证码"
                value={verificationCode}
                onChange={(event) => setVerificationCode(event.target.value.replace(/\D/g, "").slice(0, 6))}
                onFocus={() => setCodeFocused(true)}
                onBlur={() => setCodeFocused(false)}
              />
            </span>
            <button
              className="link shrink-0"
              type="button"
              disabled={!!left || code.isPending || !email.trim()}
              onClick={() => code.mutate()}
            >
              {left ? left + " 秒后重发" : "发送验证码"}
            </button>
          </span>
        </label>
      )}
      {mode === "password" && (
        <label>
          密码
          <input name="password" type="password" required minLength={8} autoComplete="current-password" />
        </label>
      )}
      {resetting && (
        <>
          <div>
            <label htmlFor="new-password">新密码</label>
            <div className="password-input">
              <input
                id="new-password"
                ref={password}
                name="password"
                type={visible ? "text" : "password"}
                required
                minLength={8}
                autoComplete="new-password"
                spellCheck={false}
                autoCapitalize="none"
                onChange={validatePasswords}
              />
              <button
                type="button"
                aria-label={visible ? "隐藏新密码" : "显示新密码"}
                title={visible ? "隐藏新密码" : "显示新密码"}
                aria-controls="new-password"
                onClick={() => setVisible(!visible)}
              >
                {visible ? <EyeOff size={19} /> : <Eye size={19} />}
              </button>
            </div>
          </div>
          <div>
            <label htmlFor="confirm-password">确认新密码</label>
            <input
              id="confirm-password"
              ref={confirmation}
              type="password"
              required
              autoComplete="new-password"
              aria-invalid={mismatch}
              aria-describedby={mismatch ? "password-error" : undefined}
              onChange={validatePasswords}
            />
            {mismatch && (
              <p id="password-error" role="alert">两次输入的新密码不一致</p>
            )}
          </div>
        </>
      )}
      {mode === "code" && (
        <p className="muted">首次使用邮箱验证码登录将自动创建账号。</p>
      )}
      {resetting && (
        <div className="muted" aria-live="polite">
          <p>请输入已注册的邮箱。新密码需满足以下全部条件。</p>
          {rules.map(([label, met]) => (
            <div key={label}>
              {met ? "✓" : "○"} {label}
            </div>
          ))}
        </div>
      )}
      <button className="primary" disabled={busy || (resetting && !ready)}>
        {resetting ? "保存密码" : "登录"}
      </button>
      {mode === "password" && (
        <button
          type="button"
          className="link"
          disabled={busy}
          onClick={() => {
            setVisible(false);
            setValidation(checkNewPassword("", ""));
            setMode("reset");
          }}
        >
          设置或重置密码
        </button>
      )}
      {resetting && (
        <button
          type="button"
          className="link"
          disabled={busy}
          onClick={() => (state?.resetPassword ? go(-1) : setMode("password"))}
        >
          {state?.resetPassword ? "返回账户设置" : "返回密码登录"}
        </button>
      )}
      {!resetting && !busy && (
        <div className="row between flex-wrap">
          <span className="muted">想在 Life 开店？</span>
          <MerchantRegistration />
        </div>
      )}
    </form>
  );
}
