import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { assignLocation, fetchLocations, useSetupRefresh } from "../../lib/stockSetup";
import type { Row } from "../../lib/orders";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 대표 로케이션 바꾸기 (관리자 11, IM-659 A, API IM-622 A): 그 창고의 사용 중 로케이션에서 고름. 화면에서 본 지금 로케이션(seenLocationId)과 다르면 서버 409.
export function LocationPickDialog({ stock, onClose, onDone }: { stock: Row; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useSetupRefresh();
  const [loc, setLoc] = useState(stock.WAREHOUSE_LOCATION_ID == null ? "" : String(stock.WAREHOUSE_LOCATION_ID));
  const locs = useQuery({
    queryKey: ["locations", String(stock.WAREHOUSE_ID), "pick"],
    queryFn: () => fetchLocations(String(stock.WAREHOUSE_ID), new URLSearchParams({ useYn: "Y", size: "200" })),
  });
  const m = useMutation({
    mutationFn: () => assignLocation(stock.STOCK_ID, loc ? Number(loc) : null, stock.WAREHOUSE_LOCATION_ID),
    onSettled: () => refresh("stock", "locations"),
    onSuccess: () => onDone(loc ? "대표 로케이션을 바꿨습니다." : "대표 로케이션을 비웠습니다."),
  });
  return (
    <Dialog title="대표 로케이션 바꾸기" open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={loc !== (stock.WAREHOUSE_LOCATION_ID == null ? "" : String(stock.WAREHOUSE_LOCATION_ID))} okText="저장" onCancel={onClose} formId="location-pick" />}>
      <form id="location-pick" className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>{String(stock.WAREHOUSE_NM)}의 사용 중인 로케이션만 고릅니다. 지금 {String(stock.LOCATION_CD ?? "없음")}.</p>
        {locs.isError && <p className={form.alert} role="alert">{errorText(locs.error)}</p>}
        <SelectField label="로케이션" value={loc} onChange={setLoc} empty="(비움)"
          list={(locs.data?.items ?? []).map((l) => [String(l.warehouseLocationId), String(l.locationCd)] as const)} />
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
