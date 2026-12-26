/** 고른 컬러의 실측표 (대기-44 B, STB-106). 컬러에 따로 있으면 그것이 그 컬러의 표 전체이고(서버가 스타일 실측에 예외를 합쳐 줌), 없으면 스타일의 표 */
type HasMeasurement = { sizeMeasurementJson?: unknown };
export const measurementOf = (product: HasMeasurement, color?: HasMeasurement | null): unknown => color?.sizeMeasurementJson ?? product.sizeMeasurementJson;
