# 원단과 기능성 표시 API (PC-401 A, PC-407 A)

18번, 2026-12-25. 가지 `s18-fabric`. **시험 전**: 응답 모양은 이대로 쓰고, 시험이 끝나면 이 줄을 고친다.
규칙의 원문은 `docs/db/3차재설계/원단_확정표_2026-12-25.md`.

## 1. 고객

- `GET /api/products/{품번}`에 `functionalClaims[]`: `claimId, type, text, agency, method, result, reportNo, issuedOn, validUntil`. 게시 중이고 성적서 기한 안인 것만. 없으면 `[]`.
- `GET /api/products/{품번}/claims/{claimId}/report`: 성적서 PDF(첨부). 게시가 끝났거나 다른 상품의 것이면 404.
- 소재 글은 지금처럼 `itemNotice`의 `소재`에 있다. 확인한 원단이 있으면 서버가 만든 글이 들어간다. 화면이 글을 나누거나 다시 만들지 않는다.

## 2. 원단 마스터 `/api/admin/fabrics` (`PRD_MASTER`)

| 요청 | 권한 | 내용 |
|---|---|---|
| `GET ?keyword=&used=&unverified=&page=&size=` | READ | `items, totalCnt, page, size`. 줄: `fabricId, rowVersion, code, name, structure, composition[{fiber, rate}], version, changedAt, changedByAdminUserId, changedByName, hasEvidence, verifiedAt, verifiedByName, responsibleAdminName, used, outdatedStyleCnt` |
| `GET /options` | READ | `FIBER, FABRIC_STRUCTURE, FABRIC_STOP_REASON, FABRIC_PART, FUNCTIONAL_CLAIM, CARE_SYMBOL`(모두 `[{code, name}]`), `admins[{adminUserId, name}]` |
| `GET /outdated-styles` | READ | 다시 볼 상품: `styleId, styleNo, styleName, fabricId, fabricCode, verifiedVersion, currentVersion, changedAt` |
| `GET /{id}` | READ | 위의 칸 + `weight, thickness, stretch, sheerness, careSymbols, description, responsibleAdminUserId, stopReason, stopDetail, successorId, successorCode, styles[], claimsToStop[{claimId, styleId, styleNo, type, text}]`(혼용률을 고치면 내려갈 표시. 완제품 시험 포함) |
| `POST` 201, `PUT /{id}` | WRITE | `code`(만들 때만), `name, structure, composition`(만들 때만), `weight, thickness, stretch, sheerness, careSymbols, description, responsibleAdminUserId, successorId`, 고칠 때 `rowVersion` |
| `POST /{id}/composition` | WRITE | `rowVersion, composition, reason`. 버전 +1, 확인과 성적서를 비움, `claimsToStop`의 기능성 표시를 내림 |
| `POST /{id}/evidence?rowVersion=` | WRITE | multipart `file`(PDF, 10MB). 확인이 비워짐 |
| `GET /{id}/evidence` | READ | PDF |
| `POST /{id}/verify` | APPROVE | `rowVersion`. 혼용률을 적은 사람은 409 |
| `POST /{id}/stop`, `/resume` | WRITE | `rowVersion, reason, detail` / `rowVersion` |

## 3. 상품의 원단 `/api/admin/styles/{styleId}/fabrics` (`PRD_STYLE`, 담당 브랜드)

자리 = 컬러(없으면 모든 컬러) + 구성품 + 부위. **한 자리의 줄을 통째로** 저장하고 확인한다.

- `GET`: `rows[]`(`styleFabricId, rowVersion, colorId, colorName, piece, part, partName, fabricId, fabricCode, fabricName, fabricVersion, currentVersion, inNotice, composition, hasFinishedEvidence, startYm, endYm, state`(PENDING, CURRENT, ENDED)`, registeredByAdminUserId, registeredByName, verifiedByName, verifiedAt, endedAt`), `textNow`(지금 원단으로 만든 글, null이면 고시에 적은 글을 그대로 씀), `textAfter`(기다리는 줄을 확인하면 될 글), `outdated`, `pieces[]`, `waiting[{colorId, piece, part, claimsToStop[{claimId, text}]}]`(기다리는 자리마다, 지금 확인하면 내려갈 표시)
- `PUT` (WRITE): `{slot: {colorId, piece, part}, seen: [{id, rowVersion}], rows: [{fabricId, partName, inNotice, composition, finishedEvidence, startYm, endYm}]}`. `seen`은 그 자리의 PENDING 줄 전부. `rows: []`면 기다리는 줄만 지운다. `composition`이 원단과 다르면 `finishedEvidence` 필수.
- `POST /verify` (APPROVE): `{slot, seen}`. 답에 `stoppedClaims[]`: 원단이 달라져 내린 표시.
- `POST /end` (APPROVE): `{slot, seen}`(CURRENT 줄 전부). 겉감은 끝낼 수 없다.
- `POST /evidence` 201 (WRITE): multipart `file` → `{path}`. `GET /{styleFabricId}/evidence`.

## 4. 기능성 표시 `/api/admin/styles/{styleId}/claims` (`PRD_STYLE`, 담당 브랜드)

- `GET`: `items[]`(`claimId, rowVersion, type, text, sort, target, fabricId, fabricCode, fabricVersion, agency, reportNo, issuedOn, method, result, validUntil, status, statusChangedAt, registeredByName, approvedByName, approvedAt, displayStartAt, displayEndAt, stopReason, reviewNeeded, openedByMe, actions[]`), `unbackedWords[{type, words[]}]`(상품 글에 있는데 게시 중인 표시가 없는 기능의 말. 알려 주기만 한다)
- `actions`: EDIT, REQUEST_REVIEW, DELETE, APPROVE, REJECT, STOP. 권한은 따로 본다.
- `POST /reports` 201: multipart `file` → `{path}`
- `POST` 201, `PUT /{id}`: `rowVersion, type, text, sort, target`(FABRIC, FINISHED_GOODS)`, fabricId, report`(path)`, agency, reportNo, issuedOn, method, result, validUntil`. 새로 적을 때 `report` 대신 `copyOf`(이 상품의 앞 표시 번호)를 주면 그 성적서를 쓴다. 고친 사람이 등록한 사람이 된다.
- `DELETE /{id}?rowVersion=`, `POST /{id}/review-request`, `/approve`(APPROVE, `{rowVersion, checks: {target, condition, version, wording}}`), `/reject`(APPROVE, `reason`), `/stop`(`reason` EVIDENCE_INSUFFICIENT, TEXT_ERROR, `detail`), `GET /{id}/report`(열 때마다 작업 로그 1행)
- **승인의 조건** (IM-1426 A, 사용자 2026-12-25 15:17): ① 승인하는 사람이 검수 요청 뒤에 `GET /{id}/report`로 성적서를 열었어야 한다(`openedByMe`). 안 열었으면 409 ② `checks` 네 가지(시험한 물건, 시험 조건, 원단과 완제품의 버전, 문구가 결과를 넘지 않음)가 모두 true. 아니면 400 ③ 적은 사람은 승인하지 못한다 ④ 원단 시험은 상품이 지금 쓰는 원단의 그 버전이어야 하고, 완제품 시험은 상품의 원단이 모두 최신 버전으로 확인돼 있어야 한다. 확인한 것, 시험 방법과 결과, 그때 상품의 원단과 버전이 작업 로그에 남는다.
- **방수와 발수**: 고른 기능과 다른 기능의 말이 문구에 있으면 400. 발수 시험(KS K 0590, ISO 4920, AATCC 22)으로 방수를, 방수 시험(ISO 811, AATCC 127)으로 발수를 적으면 400. 그 밖의 시험은 승인하는 사람이 본다.

오류: 입력 400 `STYLE_INPUT_INVALID`, 상태 409 `STYLE_STATE_CONFLICT`, 적은 사람의 승인 `STYLE_SELF_APPROVAL`, 그사이 바뀜 409 `ROW_VERSION_CONFLICT`, 없음 404 `STYLE_NOT_FOUND`.

## 5. 정해져 있지 않아 이렇게 읽은 것

1. 승인된 컬러의 모든 구성품에 확인한 겉감이 있어야 소재 글을 만든다. 하나라도 없으면 고시에 적은 글을 그대로 보인다.
2. 컬러마다 소재가 다르면 `[블랙] … [크림] …`으로 적는다.
3. 원단의 혼용률을 바꾸면 그 원단의 성적서도 비운다(옛 파일 경로는 작업 로그에 남는다).
4. 원단이 바뀌면 (사용자 2026-12-25 15:17) 원단을 시험한 표시와 완제품을 시험한 표시를 모두 내린다. 원단 마스터의 혼용률을 고친 때도, 상품에서 다른 원단이나 새 버전을 확인하거나 자리를 끝낸 때도 같다. 검수를 기다리던 완제품 표시는 작성으로 돌아간다. 원단을 처음 적은 것은 바뀐 것인지 알 수 없어 내리지 않고 `reviewNeeded`로 알린다.
5. 급히 내리는 것(`/stop`)은 승인 권한 없이도 할 수 있다.
6. 기능의 말 찾기는 막지 않고 알려 주기만 한다.
