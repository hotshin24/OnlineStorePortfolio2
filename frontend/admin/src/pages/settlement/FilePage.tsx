import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { Pagination } from "../../components/ui/Pagination";
import { label, SETTLEMENT_FILE_STATUS, SETTLEMENT_FILE_TYPE } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, isAmount, num, shortDateTime, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchFiles, fetchReconOptions, FILE_KEYS, uploadFile, type FileInfo } from "../../lib/settlementRecon";
import { useSafeAction } from "../../lib/useSafeAction";
import { useSearchForm } from "../../lib/useSearchForm";
import { ReconTabs } from "./ReconTabs";
import { DataTable, EmptyRow, NotReady, SourceNote } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 받은 정산 자료 파일 (4차 정산, 30번). 같은 기간의 파일을 다시 올리면 앞 파일은 지우지 않고 "새 파일로 바뀜"으로 남는다.
const HEADS = [["종류"], ["보낸 곳"], ["기간"], ["차수", true], ["줄", true], ["합계", true], ["세금계산서"], ["받은 때"], ["올린 사람"], ["상태"]] as const;

export function FilePage() {
  const { data: me } = useMe();
  const sf = useSearchForm(FILE_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const [open, setOpen] = useState(false);
  const [notice, setNotice] = useState("");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["settlementFiles", query.toString()], queryFn: () => fetchFiles(query), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>대사</h1>
      <ReconTabs />
      {data && <SourceNote data={data} />}
      <form className={styles.filters} aria-label="파일 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="종류" value={draft.type} onChange={(v) => set("type", v)} empty="전체" list={SETTLEMENT_FILE_TYPE} />
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} empty="전체" list={SETTLEMENT_FILE_STATUS} />
        <div className={styles.buttons}><button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button><button type="button" className={styles.reset} onClick={sf.reset}>초기화</button></div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {!data ? <NotReady loading={isLoading} error={error} retry={() => void refetch()} /> : (
        <>
          {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
          <div className={styles.countRow}>
            <p className={styles.count}>목록 <span>{num(data.totalCnt)}</span>건</p>
            {can(me, "SCM_SETTLEMENT_RECONCILIATION", "WRITE") && <button type="button" className={styles.tool} onClick={() => { setNotice(""); setOpen(true); }}>파일 올리기</button>}
          </div>
          <DataTable label="받은 파일 목록" heads={HEADS}>
            {data.items.length === 0 ? <EmptyRow cols={HEADS.length}>받은 파일이 없습니다.</EmptyRow> : data.items.map((f) => (
              <tr key={f.externalFileId}>
                <th scope="row">{label(SETTLEMENT_FILE_TYPE, f.externalFileTypeCd)}<br /><span className={styles.muted}>{f.fileNm}</span></th><td className={table.nowrap}>{f.vendorNm ?? "회사 은행"}</td><td className={table.nowrap}>{date(f.periodStartDt)} ~ {date(f.periodEndDt)}</td><td className={table.num}>{num(f.fileSn)}</td>
                <td className={table.num}>{num(f.lineCnt)}</td><td className={table.num}>{won(f.totalAmt)}</td><td className={table.nowrap}>{f.taxInvoiceApprovalNo ? `${f.taxInvoiceApprovalNo}, ${date(f.taxInvoiceIssuedDt)}` : "-"}</td>
                <td className={table.nowrap}>{shortDateTime(f.receivedAt)}</td><td className={table.nowrap}>{f.uploadedByAdminNm ?? "자동 수집"}</td>
                <td><span className={f.externalFileStatusCd === "FAILED" ? table.badgeStrong : table.badge}>{label(SETTLEMENT_FILE_STATUS, f.externalFileStatusCd)}</span>{f.loadErrorCn && <><br />{f.loadErrorCn}</>}</td>
              </tr>
            ))}
          </DataTable>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </>
      )}
      {open && <UploadDialog onClose={() => setOpen(false)} onDone={(t) => { setOpen(false); setNotice(t); }} />}
    </>
  );
}

const BILL = ["COURIER_BILL", "NOTIFICATION_BILL", "EASY_PAY_PROMOTION_BILL"];
type LineError = { rowNo: number; message: string };

function UploadDialog({ onClose, onDone }: { onClose: () => void; onDone: (t: string) => void }) {
  const options = useQuery({ queryKey: ["settlementReconOptions"], queryFn: fetchReconOptions, staleTime: 60_000 });
  const [v, setV] = useState({ type: "", vendor: "", start: "", end: "", supply: "", vat: "", invoice: "", issued: "" });
  const [file, setFile] = useState<File | null>(null);
  const put = (k: keyof typeof v) => (x: string) => setV((p) => ({ ...p, [k]: x }));
  const bank = v.type === "BANK_STATEMENT", bill = BILL.includes(v.type);
  const m = useSafeAction(["settlementFiles", "settlementDifferences"], (i: FileInfo) => uploadFile(i, file!), (r: { lineCnt: number }) => onDone(`파일을 받았습니다. ${num(r.lineCnt)}줄입니다.`));
  const errors = isApiError(m.error) && Array.isArray(m.error.body?.errors) ? (m.error.body.errors as LineError[]) : [];
  // 세금계산서는 금액 둘, 번호와 날짜가 짝이고, 번호가 있으면 금액도 있어야 한다 (WC-421 A)
  const invoiceOk = !bill || ((v.supply === "") === (v.vat === "") && (v.invoice === "") === (v.issued === "") && (v.invoice === "" || v.supply !== "") && [v.supply, v.vat].every((x) => x === "" || isAmount(x)));
  const supported = options.data?.uploadFileTypeCds ?? [];
  const vendorOk = options.data?.vendors.some((x) => String(x.externalVendorId) === v.vendor && x.fileTypeCds.includes(v.type));
  const ok = supported.includes(v.type) && (bank || !!vendorOk) && !!v.start && !!v.end && v.start <= v.end && !!file && invoiceOk;
  const text = (k: keyof typeof v, name: string, type = "text") => <label className={form.field}><span>{name}</span><input className={form.control} type={type} value={v[k]} onChange={(e) => put(k)(e.target.value)} /></label>;
  return (
    <FormDialog id="settlement-file" title="파일 올리기" okText="올리기" wide ok={ok} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate({ externalFileTypeCd: v.type, externalVendorId: bank ? null : Number(v.vendor), periodStartDt: v.start, periodEndDt: v.end, supplyAmt: bill && v.supply ? Number(v.supply) : null, vatAmt: bill && v.vat ? Number(v.vat) : null, taxInvoiceApprovalNo: bill && v.invoice ? v.invoice.trim() : null, taxInvoiceIssuedDt: bill && v.issued ? v.issued : null })}>
      <p className={form.alert}>시연용 파일만 올리세요. 실제 은행 내역이나 고객 정보가 든 파일은 올리지 마세요.</p>
      {errors.length > 0 && <DataTable label="틀린 줄" heads={[["줄", true], ["무엇이 틀렸나"]]}>{errors.slice(0, 200).map((e) => <tr key={`${e.rowNo}${e.message}`}><td className={table.num}>{num(e.rowNo)}</td><td>{e.message}</td></tr>)}</DataTable>}
      {options.error && <p className={form.alert} role="alert">{errorText(options.error)}</p>}
      <SelectField label="종류" value={v.type} onChange={(t) => setV((p) => ({ ...p, type: t, vendor: "" }))} empty="고르세요" list={supported.map((t) => [t, label(SETTLEMENT_FILE_TYPE, t)] as const)} />
      {v.type && !bank && <SelectField label="보낸 곳" value={v.vendor} onChange={put("vendor")} empty="고르세요" list={(options.data?.vendors ?? []).filter((x) => x.fileTypeCds.includes(v.type)).map((x) => [String(x.externalVendorId), x.vendorNm] as const)} />}
      {text("start", "기간 시작", "date")}
      {text("end", "기간 끝", "date")}
      {bill && <>{text("supply", "청구 공급가액 (선택)")}{text("vat", "청구 부가세 (선택)")}{text("invoice", "세금계산서 승인번호 (선택)")}{text("issued", "세금계산서 작성 일자 (선택)", "date")}</>}
      {!invoiceOk && <p className={form.small}>공급가액과 부가세, 승인번호와 작성 일자는 짝으로 적습니다. 승인번호를 적으면 금액도 적어야 합니다.</p>}
      <label className={form.field}><span>파일 (.xlsx 또는 .csv)</span><input type="file" className={form.control} accept=".xlsx,.csv" onChange={(e) => setFile(e.target.files?.[0] ?? null)} /></label>
      {bank && <p className={form.small}>상대 계좌번호는 가린 값만 저장합니다.</p>}
      <p className={form.small}>틀린 줄이 하나라도 있으면 파일을 받지 않습니다.</p>
    </FormDialog>
  );
}
