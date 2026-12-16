package com.sighs.apricityui.layout;

import com.sighs.apricityui.init.Element;

public class Position {
    public static final Position ZERO = new Position(0, 0);

    public double x;
    public double y;

    public Position(double x, double y) {
        this.x = x;
        this.y = y;
    }

    com.sighs.apricitylayout.api.geometry.Position core() {
        return new com.sighs.apricitylayout.api.geometry.Position(x, y);
    }

    static Position view(com.sighs.apricitylayout.api.geometry.Position p) {
        return p == null ? null : new Position(p.x, p.y);
    }
    public static Position getOffset(Element element) {
        if (element == null) return ZERO;
        Position cached = element.getLayout().position.get();
        if (cached != null) return cached;
        var input = AuiLayoutBridge.input(element);
        return view(input.bridge.tree.offset(input.id));
    }
    public static Position of(Element element) {
        if (element == null) return ZERO;
        var rect = AuiLayoutBridge.resolve(element).borderBox();
        return new Position(rect.x(), rect.y());
    }
    public static Position forRender(Element element) {
        if (element == null) return ZERO;
        var input = AuiLayoutBridge.input(element);
        return view(input.bridge.tree.renderOrigin(input.id));
    }

    /**
     * 解析字符串中出现的第一个数字（可带符号）。与 Size.parseNumber 的差异：
     * parseNumber 只解析前导数字，这里允许任意前缀字符（如 "translate(7px)"），
     * 因此先定位到第一个候选起点，再委托 parseNumber 完成扫描。
     */
    public static double parseSignedNumber(String str) {
        if (str == null || str.isEmpty() || "unset".equals(str)) return 0;
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            boolean signStart = (c == '-' || c == '+') && i + 1 < str.length()
                    && Character.isDigit(str.charAt(i + 1));
            if (Character.isDigit(c) || signStart) {
                Double number = Size.parseNumber(str.substring(i));
                return number == null ? 0 : number;
            }
        }
        return 0;
    }

    public Position add(Position position) {
        return new Position(x + position.x, y + position.y);
    }

    @Override
    public String toString() {
        return "[" + x + "," + y + "]";
    }
}
