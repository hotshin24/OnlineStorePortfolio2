import { errorText } from "../../lib/errors";
import { useNavigate } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { fetchWarehouses, num, txt, useWarehouseOptions } from "../../lib/stockSetup";
import { label } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { LoadingRow } from "../../components/ui/Loading";

// 관리자 11 창고 목록 (설계 운영 ① 1, WC-1 A·WC-11 A, IM-619 A). 담당 창고만 보인다 (AD-44 B). 창고 행 추가·코드·역할은 Flyway.
export function WarehouseListPage() {
  const navigate = useNavigate();
  const { roles } = useWarehouseOptions();
  const list = useQuery({ queryKey: ["warehouses"], queryFn: fetchWarehouses });
  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>창고·로케이션</h1>
      </div>
      <p className={form.small}>창고 행 추가·코드·역할은 Flyway 시드로만 바꿉니다 (IM-619 A). 담당 창고만 보입니다.</p>
      {list.error && <p className={form.alert} role="alert">{errorText(list.error)} <button type="button" disabled={list.isFetching} onClick={() => void list.refetch()}>다시 불러오기</button></p>}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead>
            <tr><th>코드</th><th>이름</th><th>역할</th><th>고객 출고</th><th>사용</th><th>담당 관리자</th><th className={table.num}>사용 중 로케이션</th></tr>
          </thead>
          <tbody>
            {list.isPending && <LoadingRow cols={7} />}
            {list.data?.length === 0 && <tr><td colSpan={7} className={table.empty}>담당 창고가 없습니다.</td></tr>}
            {(list.data ?? []).map((w) => (
              <tr key={String(w.warehouseId)} className={table.clickable} onClick={() => navigate(`/warehouses/${String(w.warehouseId)}`)}>
                <td>{txt(w.warehouseCd)}</td>
                <td>{txt(w.warehouseNm)}</td>
                <td>{label(roles, w.warehouseRoleCd)}</td>
                <td>{txt(w.customerShipmentYn)}</td>
                <td>{w.useYn === "Y" ? "사용" : <span className={table.badgeStrong}>중지</span>}</td>
                <td>{txt(w.responsibleAdminNm)}</td>
                <td className={table.num}>{num(w.activeLocationCnt)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
