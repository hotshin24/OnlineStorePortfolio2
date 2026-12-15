"use client";

import { Field } from "@/components/ui/Field";
import { PASSWORD_HINT, passwordProblem } from "@/lib/password";

// 새 비밀번호와 확인 칸 2개 (시안 #popupNewPassword, 고객 09에서 새로 만듦). 값은 부르는 쪽이 갖는다.
// 규칙 위반은 8자를 넘긴 뒤부터, 불일치는 확인 칸에 쓰기 시작한 뒤부터 보인다.
type Props = {
  password: string;
  confirm: string;
  onPassword: (v: string) => void;
  onConfirm: (v: string) => void;
};

/** 두 칸이 모두 맞으면 true */
export function newPasswordReady(password: string, confirm: string): boolean {
  return !!password && !passwordProblem(password) && password === confirm;
}

export function NewPasswordFields({ password, confirm, onPassword, onConfirm }: Props) {
  const problem = password.length >= 8 ? passwordProblem(password) : null;
  return (
    <>
      <Field
        label="Password*"
        type="password"
        name="new-password"
        autoComplete="new-password"
        maxLength={64}
        required
        value={password}
        onChange={(e) => onPassword(e.target.value)}
        hint={PASSWORD_HINT}
        error={problem ?? undefined}
      />
      <Field
        label="Confirm password*"
        type="password"
        name="confirm-password"
        autoComplete="new-password"
        maxLength={64}
        required
        value={confirm}
        onChange={(e) => onConfirm(e.target.value)}
        error={confirm && confirm !== password ? "Passwords don't match." : undefined}
      />
    </>
  );
}
