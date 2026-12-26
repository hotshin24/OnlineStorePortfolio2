/** 화면에서 담기를 확인한 뒤에만 같은 SKU 한 개를 더 담는다. 새 대화에는 남기지 않는다. */
export class RepeatBag {
  private skuId: number | null = null;

  succeeded(skuId: number) { this.skuId = skuId; }
  clear() { this.skuId = null; }

  /** undefined는 일반 대화, null은 추가할 상품을 먼저 물어야 하는 경우다. */
  request(raw: string): number | null | undefined {
    const text = raw.trim().toLowerCase().replace(/[.!?。]+$/u, '').replace(/\s+/gu, '');
    const more = /^(?:(?:하나|한개|한벌|1개)더(?:(?:추가해|담아)(?:줘|주세요|줘요)?|요)?|추가해(?:줘|주세요|줘요)?|더담아(?:줘|주세요|줘요)?)$/u.test(text);
    const yes = /^(?:네|예|응|좋아요|맞아요|네맞아요|yes|ok|okay)$/u.test(text);
    return more || (yes && this.skuId !== null) ? this.skuId : undefined;
  }
}
