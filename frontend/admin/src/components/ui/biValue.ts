export const biValue = (v: number | null | undefined, format: (n:number)=>string = String) => v == null ? "자료 없음" : format(v);
