import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { useMe } from "../../lib/session";
import { fetchActiveAdmins } from "../../lib/stocks";
import form from "../../components/ui/Form.module.css";

/** 승인 권한자가 고르는 요청 관리자 (실사 조정·정정 해제·이동 분실 정리가 함께 씀, IM-586 A). 본인은 뺀다(자기 승인 금지, IC-110 A) */
export function RequesterField({ value, onChange, required }: { value: string; onChange: (v: string) => void; required: boolean }) {
  const { data: me } = useMe();
  const admins = useQuery({ queryKey: ["activeAdmins"], queryFn: fetchActiveAdmins, staleTime: 300_000 });
  return (
    <>
      {admins.error && (
        <p className={form.alert} role="alert">
          {errorText(admins.error)}
        </p>
      )}
      <SelectField
        label={required ? "요청 관리자 (필수, 내가 승인)" : "요청 관리자 (고르면 내가 승인한 것으로 남음)"}
        value={value}
        onChange={onChange}
        list={(admins.data ?? []).filter((a) => a.adminUserId !== me?.adminUserId).map((a) => [String(a.adminUserId), `${a.adminNm} (${a.loginId})`] as const)}
        empty={required ? "고르세요" : "없음 (내가 요청)"}
      />
    </>
  );
}
