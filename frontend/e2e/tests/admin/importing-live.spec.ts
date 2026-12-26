import { randomUUID } from "node:crypto";
import { pickStyle } from "../../lib/admin";
import { expect, mdAdmin, test, dialog, choose } from "../../lib/adminFixtures";

const day = (n = 0) => new Date(Date.now() + 9 * 3600_000 + n * 86400_000).toISOString().slice(0, 10);
const at = (n = 0) => new Date(Date.now() + 9 * 3600_000 + n * 86400_000).toISOString().slice(0, 19);
const pdf = { name: "proof.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n") };
type Order = { purchaseOrderNo: string; rowVer: number };
type Shipment = { cargoShipmentId: number; updatedAt: string | null; stageCd: string; items: { cargoShipmentItemId: number }[] };

// 근거: sou_content.py WC-234 A·WC-456 A 및 C34-010 F094·F097 — 통관 완료와 타인 청구 승인 뒤 저장 상태를 화면·서버에서 다시 읽는다.
test("해외 조달: 외화 발주 → 선적 → 도착 → 통관, 부분 입고와 운송 손실 청구를 재조회", async ({ admin, page, browserName }) => {
  test.setTimeout(180_000);
  const md = await mdAdmin();
  try {
    const code = `E${randomUUID().replaceAll("-", "").slice(0, 16).toUpperCase()}`;
    type Candidate = { styleNo: string; manufacturingCountry: string[]; skus: { skuId: number }[] };
    let style: Candidate | undefined;
    for (let slot = 50 + ["chromium", "firefox", "webkit"].indexOf(browserName); slot < 90 && !style; slot += 3) {
      const candidate = await pickStyle(admin, slot);
      const detail = await admin.call<Candidate>("GET", `/api/admin/purchase-orders/styles/${candidate.STYLE_NO}`);
      if (detail.manufacturingCountry?.length && detail.skus.length) style = detail;
    }
    if (!style) throw new Error("제조국이 있는 해외 발주용 상품이 필요함");
    const supplier = await md.call<{ externalVendorId: number; rowVer: number }>("POST", "/api/admin/suppliers", {
      externalVendorId: null, vendor: { vendorCd: code, vendorNm: `해외시험 ${code}`, businessRegistrationNo: null, contractStartDt: null, contractEndDt: null },
      terms: { sewing: false, fabric: false, trim: false, fullPackage: true, productionCountryCd: style.manufacturingCountry[0], paymentTermCd: "MONTH_END", paymentDayCnt: 30, defaultProductionMethodCd: "FOB", representativeNm: null, taxInvoiceAgreedDayNo: null, companySizeCd: "OVERSEAS", companySizeConfirmedDt: day(), priorYearRevenueAmt: 1000000000000, agreedLeadDayCnt: null, defaultMoqPerColorQty: null, defaultMoqPerOrderQty: null, tradeCurrencyCd: "USD", incotermsCd: "FOB" }, contacts: [],
    });
    await md.call("POST", `/api/admin/suppliers/${supplier.externalVendorId}/trade-status`, { rowVer: supplier.rowVer, tradeStatusCd: "ACTIVE", reason: "실서버 시험", tradeEndDt: null });
    const warehouses = await admin.call<{ warehouseId: number; warehouseNm: string }[]>("GET", "/api/admin/warehouses");
    const warehouse = warehouses.find(x => x.warehouseNm.includes("이천"))!;
    expect(warehouse).toBeTruthy();
    const production = await md.call<{ productionPlanId: number; rowVer: number }>("POST", "/api/admin/production-plans", { styleNo: style.styleNo, plan: { plannedQty: 10, targetInboundDt: day(20), reorder: false, planReasonCn: "해외 조달 시험 계획" } });
    await admin.call("POST", `/api/admin/production-plans/${production.productionPlanId}/approve`, { rowVer: production.rowVer });
    let order = await md.call<Order>("POST", "/api/admin/purchase-orders", {
      supplierVendorId: supplier.externalVendorId, styleNo: style.styleNo, productionMethodCd: "FOB", manufacturingCountryCd: style.manufacturingCountry[0], supplierStyleNo: null, dueDt: day(20), deliveryWarehouseId: warehouse.warehouseId, paymentTermCd: "MONTH_END", paymentDayCnt: 30, currencyCd: "USD", incotermsCd: "FOB", productionPlanId: production.productionPlanId,
      lines: [{ skuId: style.skus[0].skuId, supplierItemNo: null, orderQty: 10, unitPriceAmt: 20 }],
      terms: { inspectionMethodCn: "입고 전수 검사", paymentMethodCn: "월말 계좌 이체", deductions: [], priceLinkageCd: "NOT_LINKED_AGREED", priceLinkageReasonCn: "시험 계약 미연동 합의", priceLinkage: null, issueMethodCd: "EMAIL", signMethodCd: "SEAL" },
    });
    const op = `/api/admin/purchase-orders/${order.purchaseOrderNo}`;
    order = await md.upload<Order>(`${op}/document`, { file: pdf });
    order = await md.call<Order>("POST", `${op}/submit`, { rowVer: order.rowVer });
    await admin.call("POST", `${op}/confirm`, { rowVer: order.rowVer });
    // 근거: C34-004 2항 — 시험 선적의 출항은 이 발주의 확정 뒤여야 한다. 초 단위 일시가 확정 시각보다 앞서지 않게 기다린다.
    await page.waitForTimeout(1100);
    const options = await admin.call<{ plans: { inboundPlanId: number; purchaseOrderNo: string }[]; vendors: { externalVendorId: number; vendorTypeCd: string }[] }>("GET", `/api/admin/cargo-shipments/options?orderNo=${order.purchaseOrderNo}`);
    const plan = options.plans.find(x => x.purchaseOrderNo === order.purchaseOrderNo)!;
    const vendor = async (vendorTypeCd: string, suffix: string) => admin.call<{ externalVendorId: number }>("POST", "/api/admin/external-vendors", { vendorTypeCd, vendorCd: `${code}_${suffix}`, vendorNm: `해외시험 ${suffix} ${code}`, businessRegistrationNo: null, contractStartDt: null, contractEndDt: null, responsibleAdminUserId: null, customerServicePhoneNo: null, memoCn: "실서버 시험 자료" });
    const forwarder = await vendor("FORWARDER", "FW");
    const broker = await vendor("CUSTOMS_BROKER", "CB");
    expect(plan).toBeTruthy();
    let ship = await admin.call<Shipment>("POST", "/api/admin/cargo-shipments", { billOfLadingNo: code, forwarderVendorId: forwarder.externalVendorId, transportModeCd: "SEA", loadingPortNm: "상하이", dischargePortNm: "부산", departedAt: at(), expectedArrivalAt: at(), containerCnt: 1, boxCnt: 1, items: [{ inboundPlanId: plan.inboundPlanId, shippedQty: 10 }] });
    const sp = `/api/admin/cargo-shipments/${ship.cargoShipmentId}`;
    await admin.call("POST", `${sp}/arrive`, { updatedAt: ship.updatedAt, arrivedAt: at() });
    ship = await admin.call<Shipment>("GET", sp);
    expect(ship.stageCd).toBe("ARRIVED");
    await page.goto(`/cargo-shipments/${ship.cargoShipmentId}`);
    await expect(page.locator("main")).toContainText(code);
    // 통관 환율은 전역 시험 DB의 고시값을 읽는다. 없으면 시험을 실패시켜 준비 누락을 드러낸다.
    await admin.call("PUT", `${sp}/customs`, { updatedAt: ship.updatedAt, customs: { importDeclarationNo: code, declaredDt: day(), customsBrokerVendorId: broker.externalVendorId, customsValueKrwAmt: 280000, customsDutyAmt: 0, importVatAmt: 28000, items: [{ cargoShipmentItemId: ship.items[0].cargoShipmentItemId, hsCodeNo: "6109100000", customsDutyRt: 0, dutyRateEvidenceCn: "시험 세율 증빙", goodsCustomsAmt: 280000, freightCustomsAmt: 0, insuranceCustomsAmt: 0, providedMaterialCustomsAmt: 0, otherCustomsAmt: 0, customsDutyAmt: 0, importVatAmt: 28000 }] } });
    ship = await admin.call<Shipment>("GET", sp);
    expect(ship.stageCd).toBe("DECLARED");
    await page.reload();
    await page.getByRole("button", { name: "통관 완료", exact: true }).click();
    const clear = dialog(page, "통관 완료");
    await clear.getByLabel("수입신고 수리일", { exact: true }).fill(day());
    await clear.getByLabel("수입세금계산서 번호 (있으면)").fill(code);
    await clear.getByRole("button", { name: "통관 완료", exact: true }).click();
    await expect(clear).toBeHidden();
    expect((await admin.call<Shipment>("GET", sp)).stageCd).toBe("CLEARED");
    await page.reload(); await expect(page.locator("main")).toContainText("통관");

    // 열 장 중 여섯 장만 입고: 남은 네 장은 다음 입고 대상에 남아야 한다.
    type Receipt = { receiptNo: string; rowVer: number; lines: { receiptLineId: number; receivedQty: number }[] };
    let receipt = await admin.call<Receipt>("POST", "/api/admin/receipts", { warehouseId: warehouse.warehouseId, inboundPlanIds: [plan.inboundPlanId], expectedArrivalDt: day(), targetAt: null, responsibleAdminUserId: null });
    const rp = `/api/admin/receipts/${receipt.receiptNo}`;
    receipt = await admin.call<Receipt>("POST", `${rp}/arrive`, { rowVer: receipt.rowVer, arrivedAt: at(), arrivedBoxCnt: 1, incomingWaybillNo: null });
    receipt = await admin.call<Receipt>("PUT", `${rp}/count`, { rowVer: receipt.rowVer, lines: [{ receiptLineId: receipt.lines[0].receiptLineId, countedQty: 6 }], extras: [] });
    await admin.upload(`${rp}/complete?rowVer=${receipt.rowVer}&certificateIssuedAt=${encodeURIComponent(at())}`, { certificate: pdf });
    const received = await admin.call<Receipt>("GET", rp);
    expect(received.lines.reduce((n,x) => n+x.receivedQty,0)).toBe(6);
    const expected = await admin.call<{ inboundPlanId: number; remainingQty: number }[]>("GET", `/api/admin/receipts/expected?orderNo=${order.purchaseOrderNo}`);
    expect(expected.find(x => x.inboundPlanId === plan.inboundPlanId)?.remainingQty).toBe(4);
    await page.goto(`/receipts/${receipt.receiptNo}`); await expect(page.locator("main")).toContainText(receipt.receiptNo);

    const me = await md.call<{ adminUserId: number }>("GET", "/api/admin/me");
    const claim = await md.call<{ cargoLossClaimNo: string; rowVer: number }>("POST", "/api/admin/cargo-loss-claims", { cargoShipmentId: ship.cargoShipmentId, lossClaimTypeCd: "CARRIER_COMPENSATION", counterpartyVendorId: forwarder.externalVendorId, lossConfirmedDt: day(), currencyCd: "USD", claimDueDt: day(20), claimDueBasis: "운송 계약 기한", responsibleAdminUserId: me.adminUserId, items: [{ cargoShipmentItemId: ship.items[0].cargoShipmentItemId, lostQty: 4, claimForeignAmt: 80 }] });
    const cp = `/api/admin/cargo-loss-claims/${claim.cargoLossClaimNo}`;
    const read = await admin.call<{ items: { lostQty: number }[]; claimForeignAmt: number }>("GET", cp);
    expect(read.items[0].lostQty).toBe(4); expect(read.claimForeignAmt).toBe(80);
    await page.goto(`/cargo-loss-claims/${claim.cargoLossClaimNo}`);
    await expect(page.locator("main")).toContainText(claim.cargoLossClaimNo);
    await page.reload(); await expect(page.locator("main")).toContainText("80");
    type Claim = { rowVer: number; lossClaimStatusCd: string; requestedAt: string | null; approvedAt: string | null };
    const readClaim = () => admin.call<Claim>("GET", cp);
    try {
      await page.getByRole("button", { name: "증빙 올리기", exact: true }).click();
      const evidence = dialog(page, "증빙 올리기");
      await choose(evidence.getByRole("combobox", { name: "종류", exact: true }), "LOSS_REPORT");
      await evidence.getByLabel("PDF (10MB까지)").setInputFiles(pdf);
      await evidence.getByRole("button", { name: "올리기", exact: true }).click();
      await expect(evidence).toBeHidden();
      await md.call("POST", `${cp}/request`, { rowVer: (await readClaim()).rowVer });
      expect((await readClaim()).requestedAt).toBeTruthy();
      await page.reload();
      await page.getByRole("button", { name: "승인", exact: true }).click();
      const approve = dialog(page, "청구 승인");
      await expect(approve).toContainText("80");
      await approve.getByRole("button", { name: "승인", exact: true }).click();
      await expect(approve).toBeHidden();
      await page.reload();
      expect((await readClaim()).approvedAt).toBeTruthy();
      await expect(page.getByRole("button", { name: "청구한 것으로 적기", exact: true })).toBeVisible();
    } finally {
      const current = await readClaim();
      if (current.lossClaimStatusCd !== "CANCELED") {
        await admin.call("POST", `${cp}/cancel`, { rowVer: current.rowVer, reason: "시험 종료·실제 청구하지 않음" });
        expect((await readClaim()).lossClaimStatusCd).toBe("CANCELED");
      }
      // 근거: C34-010 반복 실행·sou_content.py 입고 정정 — 미검수 부분입고를 0으로 정정해 시험이 더한 검수대기 재고를 돌린다.
      await admin.call("POST", `${rp}/correct`, { reason: "시험 부분입고 원복", lines: [{ inboundPlanId: plan.inboundPlanId, receivedQty: 0 }] });
      const restored = await admin.call<{ inboundPlanId: number; remainingQty: number }[]>("GET", `/api/admin/receipts/expected?orderNo=${order.purchaseOrderNo}`);
      expect(restored.find(x => x.inboundPlanId === plan.inboundPlanId)?.remainingQty).toBe(10);
    }

  } finally { await md.close(); }
});
