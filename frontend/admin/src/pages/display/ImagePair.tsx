import { useState } from "react";
import { uploadImage } from "../../lib/display";
import { errorText } from "../../lib/errors";
import { mediaSrc } from "../../lib/products";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import own from "./Display.module.css";

type ImageKind = "exhibitions" | "display-contents" | "home-pages";
type Pair = { pcImage: string; mobileImage: string };

/** PC와 모바일 이미지 한 쌍. 고르면 바로 올리고, 저장해야 붙는다. 둘 다 있거나 둘 다 없어야 한다 */
export function ImagePair({ kind = "exhibitions", name, value, onChange, onBusy }: { kind?: ImageKind; name: string; value: Pair; onChange: (v: Partial<Pair>) => void; onBusy: (n: 1 | -1) => void }) {
  return (
    <div>
      <div className={own.images}>
        <ImageField kind={kind} label={`${name} PC`} path={value.pcImage} onPath={(pcImage) => onChange({ pcImage })} onBusy={onBusy} />
        <ImageField kind={kind} label={`${name} 모바일`} path={value.mobileImage} onPath={(mobileImage) => onChange({ mobileImage })} onBusy={onBusy} />
      </div>
      <p className={form.small}>JPG나 PNG, 10MB까지. PC와 모바일을 함께 넣습니다. 이미지에 글을 넣지 마세요. 화면 읽기 프로그램과 작은 화면에서 읽을 수 없습니다. 글은 이름과 요약에 씁니다.</p>
    </div>
  );
}

/** 이미지 하나 */
export function ImageField({ kind, label, path, onPath, onBusy }: { kind: ImageKind; label: string; path: string; onPath: (v: string) => void; onBusy: (n: 1 | -1) => void }) {
  const [busy, setBusy] = useState(false);
  const [failedPath, setFailedPath] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const pick = async (file: File | undefined) => {
    if (!file) return;
    setBusy(true);
    onBusy(1);
    setError(null);
    try {
      onPath((await uploadImage(kind, file)).path);
    } catch (e) {
      setError(e);
    } finally {
      setBusy(false);
      onBusy(-1);
    }
  };
  return (
    <div className={own.image}>
      <label className={form.field}>
        <span>{label}</span>
        <input type="file" className={form.control} accept="image/jpeg,image/png" disabled={busy} onChange={(e) => { void pick(e.target.files?.[0]); e.target.value = ""; }} />
      </label>
      {busy && <p className={form.small} role="status">올리는 중…</p>}
      {error != null && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {path && <><img src={mediaSrc(path)} alt={`${label} 이미지`} onLoad={() => setFailedPath(null)} onError={() => setFailedPath(path)} />{failedPath === path && <p className={form.alert} role="alert">{label}: 사진을 불러오지 못했습니다. 사진을 다시 올려 주세요.</p>}<button type="button" className={styles.toolSmall} disabled={busy} onClick={() => onPath("")}>{label} 빼기</button></>}
    </div>
  );
}
