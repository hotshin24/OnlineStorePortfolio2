package com.shop.ai.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.shop.ai.tool.AiTool.row;

/** 실측표 JSON을 줄로 편다. 단품은 {"M":{"TOTAL_LENGTH":70}}, 세트는 {"1":{"M":{…}}}처럼 구성품 번호가 하나 더 있다 */
final class Measurements {

    private Measurements() {}

    static List<Map<String, Object>> read(Object json, Function<String, String> partName) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (StyleTools.json(json) instanceof Map<?, ?> m) m.forEach((k, v) -> {
            if (!(v instanceof Map<?, ?> in)) return;
            if (in.values().stream().anyMatch(x -> x instanceof Map)) in.forEach((size, parts) -> add(out, k + "번 구성품", size, parts, partName));
            else add(out, null, k, in, partName);
        });
        return out;
    }

    private static void add(List<Map<String, Object>> out, String piece, Object size, Object parts, Function<String, String> partName) {
        if (parts instanceof Map<?, ?> p) p.forEach((part, cm) -> {
            if (!(cm instanceof Number)) return;
            Map<String, Object> r = row("size", size.toString(), "part", part.toString(), "partNm", partName.apply(part.toString()), "cm", cm);
            if (piece != null) r.put("piece", piece);
            out.add(r);
        });
    }
}
