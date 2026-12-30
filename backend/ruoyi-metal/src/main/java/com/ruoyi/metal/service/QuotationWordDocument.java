package com.ruoyi.metal.service;

import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Copies the customer quotation HTML/Word template and fills business values only.
 * Template resources: {@code templates/quotation-template.htm} + data-row fragment.
 */
public final class QuotationWordDocument {
    private static final String TEMPLATE = "/templates/quotation-template.htm";
    private static final String DATA_ROW = "/templates/quotation-data-row.fragment.htm";

    private QuotationWordDocument() {}

    public static void write(OutputStream out, Map<String, Object> quote) throws Exception {
        String html = resource(TEMPLATE);
        String rowTemplate = resource(DATA_ROW);

        String demand = firstNonBlank(text(quote.get("customerName")), text(quote.get("demandParty")));
        String no = text(quote.get("quoteNo"));
        String date = text(quote.get("createTime"));
        if (date.length() >= 10) date = date.substring(0, 10);
        String cycle = text(quote.get("productionCycle"));
        if (cycle.isBlank()) cycle = "30个工作日";
        String validity = text(quote.get("metalPriceValidity"));
        if (validity.isBlank()) validity = "24小时";
        String total = BusinessDecimal.display(quote.get("totalPrice"));
        String lower = total.isBlank() ? "" : total;
        String upper = total.isBlank() ? "" : chineseAmount(total);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) quote.get("items");
        if (items == null || items.isEmpty()) {
            html = html.replace("{{DATA_ROWS}}", fillRow(rowTemplate, new String[]{"", "", "", "", "", "", "", "", "最终以成品实际重量结算。"}));
        } else {
            StringBuilder rows = new StringBuilder();
            for (int i = 0; i < items.size(); i++) {
                var item = items.get(i);
                String loss = item.get("lossRate") != null ? text(item.get("lossRate")) + "%" : text(item.get("lossWeight"));
                rows.append(fillRow(rowTemplate, new String[]{
                        text(item.get("category")),
                        specification(item),
                        text(item.get("quantity")),
                        text(item.get("totalWeight") != null ? item.get("totalWeight") : item.get("unitWeight")),
                        loss,
                        text(item.get("processingPrice")),
                        text(item.get("metalPrice")),
                        text(item.get("totalPrice")),
                        i == 0 ? "最终以成品实际重量结算。" : ""
                }));
            }
            html = html.replace("{{DATA_ROWS}}", rows.toString());
        }

        html = html
                .replace("{{DEMAND}}", escape(demand))
                .replace("{{QUOTE_NO}}", escape(no))
                .replace("{{DATE}}", escape(date))
                .replace("{{CYCLE}}", escape(cycle))
                .replace("{{VALIDITY}}", escape(validity))
                .replace("{{TOTAL_LOWER}}", escape(lower))
                .replace("{{TOTAL_UPPER}}", escape(upper));

        out.write(html.getBytes(StandardCharsets.UTF_8));
    }

    private static String fillRow(String rowTemplate, String[] cells) {
        String row = rowTemplate;
        for (int i = 0; i < cells.length; i++) {
            row = row.replace("{{C" + i + "}}", escape(cells[i] == null ? "" : cells[i]));
        }
        return row;
    }

    private static String specification(Map<String, Object> item) {
        Object fields = item.get("dimensionFields");
        Object dims = item.get("dimensions");
        if (!(fields instanceof List<?> list) || !(dims instanceof Map<?, ?> map) || list.isEmpty()) {
            return text(item.get("productType"));
        }
        StringBuilder sb = new StringBuilder();
        for (Object field : list) {
            if (!(field instanceof Map<?, ?> f)) continue;
            Object key = f.get("key"), label = f.get("label"), unit = f.get("unit");
            Object value = map.get(key);
            if (value == null || text(value).isBlank()) continue;
            if (sb.length() > 0) sb.append('；');
            sb.append(text(label)).append(text(value)).append(unit == null ? "" : text(unit));
        }
        return sb.length() == 0 ? text(item.get("productType")) : sb.toString();
    }

    private static String resource(String path) throws Exception {
        try (InputStream in = QuotationWordDocument.class.getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("missing template " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String escape(String value) {
        if (value == null || value.isEmpty()) return "";
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private static String firstNonBlank(String a, String b) {
        return a == null || a.isBlank() ? (b == null ? "" : b) : a;
    }

    private static String text(Object value) {
        return value == null ? "" : Objects.toString(value).trim();
    }

    static String chineseAmount(String amount) {
        BigDecimal value;
        try {
            value = new BigDecimal(amount).setScale(2, RoundingMode.HALF_UP);
        } catch (Exception e) {
            return amount;
        }
        if (value.signum() < 0) return "负" + chineseAmount(value.abs().toPlainString());
        if (value.signum() == 0) return "零元整";
        String[] digits = {"零", "壹", "贰", "叁", "肆", "伍", "陆", "柒", "捌", "玖"};
        String[] units = {"", "拾", "佰", "仟"};
        String[] sections = {"", "万", "亿"};
        long cents = value.movePointRight(2).longValueExact();
        long yuan = cents / 100;
        int jiao = (int) ((cents / 10) % 10);
        int fen = (int) (cents % 10);
        StringBuilder sb = new StringBuilder();
        if (yuan > 0) {
            String num = Long.toString(yuan);
            int len = num.length();
            boolean zero = false;
            for (int i = 0; i < len; i++) {
                int digit = num.charAt(i) - '0';
                int pos = len - i - 1;
                int section = pos / 4;
                int unit = pos % 4;
                if (digit == 0) {
                    zero = true;
                    if (unit == 0 && section > 0 && needsSection(num, i)) {
                        sb.append(sections[section]);
                        zero = false;
                    }
                } else {
                    if (zero) {
                        sb.append("零");
                        zero = false;
                    }
                    sb.append(digits[digit]).append(units[unit]);
                    if (unit == 0) sb.append(sections[section]);
                }
            }
            sb.append("元");
        }
        if (jiao == 0 && fen == 0) sb.append("整");
        else {
            if (jiao > 0) sb.append(digits[jiao]).append("角");
            else if (yuan > 0 && fen > 0) sb.append("零");
            if (fen > 0) sb.append(digits[fen]).append("分");
        }
        return sb.toString();
    }

    private static boolean needsSection(String num, int index) {
        int pos = num.length() - index - 1;
        if (pos % 4 != 0) return false;
        int start = Math.max(0, index - 3);
        for (int i = start; i <= index; i++) if (num.charAt(i) != '0') return true;
        return false;
    }
}
