package com.sighs.apricityui.element;

import com.sighs.apricityui.layout.AuiLayoutBridge;
import com.sighs.apricitylayout.api.content.InlineContent.WrappedText;
import com.sighs.apricityui.layout.Box;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.mojang.blaze3d.vertex.PoseStack;
import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricityui.parser.Color;
import com.sighs.apricityui.render.Drawer;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.event.Event;
import com.sighs.apricityui.render.FontDrawer;
import com.sighs.apricityui.render.Graph;
import com.sighs.apricityui.render.PoseMatrices;
import com.sighs.apricityui.render.Rect;
import com.sighs.apricityui.resource.Font;
import com.sighs.apricityui.style.*;
import com.sighs.apricityui.util.TextMetrics;

import java.util.*;

import com.sighs.apricityui.style.Interaction;
import com.sighs.apricityui.style.Text;
import dev.latvian.mods.rhino.util.HideFromJS;

public abstract class AbstractText extends Element {
    protected static final int MAX_UNDO_STACK = 128;
    protected final Deque<TextState> undoStack = new ArrayDeque<>();
    protected int maxLength = 256;
    protected int cursor = 0;
    // A soft wrap shares one UTF-16 offset between the preceding end and the next start.
    private boolean caretAtLineStart;
    protected long lastBlinkTime = 0;
    protected String placeholder = "";
    protected String cachedValue = "";
    protected int selectionStart = 0;
    protected int selectionEnd = 0;
    protected String selectionDirection = "none";
    protected boolean selecting = false;
    protected int selectionAnchor = 0;
    protected boolean restoringUndo = false;
    protected boolean composing = false;
    private String focusValueSnapshot = "";

    protected AbstractText(Document document, String tagName) {
        super(document, tagName);
        ensureValue();
        focusValueSnapshot = value;
        clearSelection();
        addSelectionEventListeners();
        addInternalEventListener("focus", event -> focusValueSnapshot = getValue());
        addInternalEventListener("blur", event -> {
            String currentValue = getValue();
            if (!Objects.equals(focusValueSnapshot, currentValue)) {
                dispatchChangeEvent();
                focusValueSnapshot = currentValue;
            }
        });
    }

    private static String normalizeSelectionDirection(String direction) {
        if ("backward".equalsIgnoreCase(direction)) return "backward";
        if ("forward".equalsIgnoreCase(direction)) return "forward";
        return "none";
    }

    private void addSelectionEventListeners() {
        addEventListener("mousedown", event -> {
            if (!(event instanceof MouseEvent mouseEvent)) return;
            if (!canEditText() && !canSelectText()) return;
            if (mouseEvent.button == 2) {
                // 中键粘贴：Linux 主选区语义的跨平台等效实现 —— 把当前文档选区文本
                // 插入到光标处（若输入控件自身有选区则替换之），不清除文档选区、
                // 不进入输入控件自己的选区流程。
                if (canEditText() && document != null) {
                    String primary = document.getDocumentSelectedText();
                    if (primary != null && !primary.isEmpty()) {
                        insertText(primary, "insertFromPaste");
                    }
                }
                return;
            }
            if (document != null) {
                document.clearAllTextSelectionsExcept(this);
            }

            if (canSelectText() && Interaction.isUserSelectAll(this)) {
                selectAll();
                selecting = false;
                clampScroll();
                return;
            }

            locateCursor(mouseEvent.offsetX, mouseEvent.offsetY);
            if (canSelectText() && mouseEvent.shiftKey) {
                if (!hasSelection()) selectionAnchor = selectionStart;
                selectionStart = selectionAnchor;
                selectionEnd = cursor;
                updateSelectionDirection();
            } else {
                selectionAnchor = cursor;
                if (canSelectText()) clearSelection();
            }
            selecting = canSelectText();
            clampScroll();
        });

        addEventListener("mousemove", event -> {
            if (!(event instanceof MouseEvent mouseEvent) || !canSelectText()) return;
            if (!selecting || document.getPressedElement() != this) return;

            locateCursor(mouseEvent.offsetX, mouseEvent.offsetY);
            selectionStart = selectionAnchor;
            selectionEnd = cursor;
            updateSelectionDirection();
            clampScroll();
        });

        addEventListener("mouseup", event -> selecting = false);
    }

    @Override
    protected void onInitFromDom(Element origin) {
        String placeholderAttr = getAttribute("placeholder");
        // getAttribute 缺省时返回 null，不能把字段初始值 "" 覆盖成 null（渲染侧会 NPE，issue#87）
        placeholder = placeholderAttr == null ? "" : placeholderAttr;
        String maxLengthAttr = getAttribute("maxlength");
        int parsed = Size.parse(maxLengthAttr);
        if (parsed > 0) maxLength = parsed;

        value = singleLineValue(value);
        ensureValue();
        cursor = Math.min(cursor, value.length());
        selectionAnchor = cursor;
        clearSelection();
    }

    @Override
    public void setAttribute(String name, String value) {
        super.setAttribute(name, value);
        syncTextAttribute(name, value);
    }

    @Override
    public void removeAttribute(String name) {
        super.removeAttribute(name);
        syncTextAttribute(name, null);
    }

    private void syncTextAttribute(String name, String attrValue) {
        if (name.equals("placeholder")) {
            placeholder = attrValue == null ? "" : attrValue;
            return;
        }

        if (name.equals("maxlength")) {
            int parsed = Size.parse(attrValue == null ? "" : attrValue);
            maxLength = parsed > 0 ? parsed : 256;
            return;
        }

        if (name.equals("value") || name.equals("type")) value = singleLineValue(value);
        if (name.equals("value")) {
            ensureValue();
            cursor = Math.min(cursor, value.length());
            selectionAnchor = cursor;
            clearSelection();
            undoStack.clear();
            getRenderer().text.clear();
        }
    }

    // Preserve the raw value attribute for form resets. Only text-entry input types
    // strip line breaks in their live value. Other controls keep their own rules.
    private String singleLineValue(String raw) {
        if (raw == null || supportsMultilineInput() || raw.indexOf('\r') < 0 && raw.indexOf('\n') < 0) return raw;
        return switch (getType()) {
            case "text", "search", "tel", "url", "email", "password", "number" -> normalizeInsertedText(raw);
            default -> raw;
        };
    }

    @Override
    public void setValue(String value) {
        caretAtLineStart = false;
        super.setValue(singleLineValue(value));
    }

    @Override
    public void setDefaultValue(String value) {
        super.setDefaultValue(value);
        this.value = singleLineValue(this.value);
    }

    @Override
    protected void restoreFormValue(String restored) {
        super.restoreFormValue(singleLineValue(restored));
    }

    protected void ensureValue() {
        if (value == null) value = "";
    }

    public boolean canEditText() {
        return !isDisabled() && !hasAttribute("readonly");
    }

    public boolean canSelectText() {
        return Interaction.isUserSelectable(this);
    }

    public boolean isMultiline() {
        return supportsMultilineInput();
    }

    protected boolean supportsMultilineInput() {
        return false;
    }

    public int getCursor() {
        return cursor;
    }

    public int getSelectionStart() {
        return Math.min(selectionStart, value == null ? 0 : value.length());
    }

    public int getSelectionEnd() {
        return Math.min(selectionEnd, value == null ? 0 : value.length());
    }

    public String getSelectionDirection() {
        return selectionDirection;
    }

    public void setSelectionRange(int start, int end) {
        setSelectionRange(start, end, "none");
    }

    public void setSelectionRange(int start, int end, String direction) {
        ensureValue();
        int length = value.length();
        int safeStart = clamp(start, 0, length);
        int safeEnd = clamp(end, 0, length);
        if (safeStart == safeEnd) {
            safeStart = safeEnd = snapTextBoundary(value, safeStart, false);
        } else {
            boolean forward = safeStart < safeEnd;
            int low = snapTextBoundary(value, Math.min(safeStart, safeEnd), false);
            int high = snapTextBoundary(value, Math.max(safeStart, safeEnd), true);
            safeStart = forward ? low : high;
            safeEnd = forward ? high : low;
        }
        selectionStart = safeStart;
        selectionEnd = safeEnd;
        selectionDirection = normalizeSelectionDirection(direction);
        selectionAnchor = "backward".equals(selectionDirection) ? safeEnd : safeStart;
        caretAtLineStart = false;
        cursor = safeEnd;
        clampScroll();
    }

    public void select() {
        ensureValue();
        setSelectionRange(0, value.length(), "forward");
    }

    public void setRangeText(String replacement) {
        setRangeText(replacement, getSelectionStart(), getSelectionEnd(), "preserve");
    }

    public void setRangeText(String replacement, int start, int end, String selectionMode) {
        ensureValue();
        if (!canEditText()) return;
        int safeStart = clamp(Math.min(start, end), 0, value.length());
        int safeEnd = clamp(Math.max(start, end), 0, value.length());
        boolean collapsed = safeStart == safeEnd;
        safeStart = snapTextBoundary(value, safeStart, false);
        safeEnd = collapsed ? safeStart : snapTextBoundary(value, safeEnd, true);
        String normalized = normalizeInsertedText(replacement == null ? "" : replacement);
        if (!dispatchBeforeInputEvent("insertReplacementText", normalized)) return;
        pushUndoState();
        value = value.substring(0, safeStart) + normalized + value.substring(safeEnd);
        caretAtLineStart = false;
        int nextStart = safeStart;
        int nextEnd = safeStart + normalized.length();
        if ("select".equalsIgnoreCase(selectionMode)) {
            selectionStart = nextStart;
            selectionEnd = nextEnd;
            selectionDirection = "forward";
            cursor = nextEnd;
        } else if ("start".equalsIgnoreCase(selectionMode)) {
            clearSelection();
            cursor = nextStart;
            clearSelection();
        } else if ("end".equalsIgnoreCase(selectionMode)) {
            clearSelection();
            cursor = nextEnd;
            clearSelection();
        } else {
            int delta = normalized.length() - (safeEnd - safeStart);
            int cursorValue = clamp(cursor + delta, 0, value.length());
            cursor = cursorValue;
            clearSelection();
        }
        clampScroll();
        getRenderer().text.clear();
        dispatchInputEvent("insertReplacementText", normalized);
    }

    public void beginComposition(String data) {
        Event composition = new Event.CompositionEvent(this, "compositionstart", true, data);
        ((Event.CompositionEvent) composition).isComposing = true;
        composing = true;
        Event.tiggerEvent(composition);
    }

    public void updateComposition(String data) {
        Event composition = new Event.CompositionEvent(this, "compositionupdate", true, data);
        ((Event.CompositionEvent) composition).isComposing = true;
        Event.tiggerEvent(composition);
    }

    public void endComposition(String data) {
        Event composition = new Event.CompositionEvent(this, "compositionend", true, data);
        ((Event.CompositionEvent) composition).isComposing = false;
        Event.tiggerEvent(composition);
        composing = false;
    }

    public boolean hasSelection() {
        return selectionStart != selectionEnd;
    }

    protected int selMin() {
        return Math.min(selectionStart, selectionEnd);
    }

    protected int selMax() {
        return Math.max(selectionStart, selectionEnd);
    }

    public void clearSelection() {
        selectionStart = cursor;
        selectionEnd = cursor;
        selectionDirection = "none";
        addDirtyFlags(Drawer.REPAINT);
    }

    public void selectAll() {
        ensureValue();
        cursor = value.length();
        selectionAnchor = 0;
        selectionStart = 0;
        selectionEnd = cursor;
        selectionDirection = "forward";
        clampScroll();
    }

    public String getSelectedText() {
        ensureValue();
        if (!hasSelection()) return "";
        return value.substring(selMin(), selMax());
    }

    public void replaceSelection(String str) {
        replaceSelection(str, "deleteContentBackward");
    }

    /**
     * 用 {@code str} 替换当前选区；空串即删除，删除走 {@code deleteInputType}。
     * 浏览器按来源区分删除事件的 inputType（Backspace/Delete 用
     * {@code deleteContentBackward/Forward}，剪切用 {@code deleteByCut}）。
     */
    public void replaceSelection(String str, String deleteInputType) {
        if (!canEditText()) return;
        String normalized = str == null ? "" : normalizeInsertedText(str);
        if (normalized.isEmpty()) {
            if (!hasSelection()) return;
            if (!dispatchBeforeInputEvent(deleteInputType, null)) return;
            pushUndoState();
            sliceText(selMin(), selMax(), deleteInputType);
            return;
        }
        insertText(normalized);
    }

    public void insertText(String str) {
        insertText(str, "insertText");
    }

    /**
     * 插入文本，{@code inputType} 按浏览器规范区分来源：键入 {@code insertText}、
     * 粘贴 {@code insertFromPaste}、拖放 {@code insertFromDrop}、中键主选区
     * {@code insertFromPaste}。
     */
    public void insertText(String str, String inputType) {
        if (!canEditText()) return;
        if (str == null || str.isEmpty()) return;

        ensureValue();
        str = normalizeInsertedText(str);
        if (str.isEmpty()) return;
        if (!dispatchBeforeInputEvent(inputType, str)) return;
        pushUndoState();

        if (hasSelection()) {
            int min = selMin();
            int max = selMax();
            value = value.substring(0, min) + value.substring(max);
            cursor = min;
        }

        int allowed = maxLength - value.length();
        if (allowed <= 0) {
            selectionAnchor = cursor;
            clearSelection();
            clampScroll();
            return;
        }
        if (str.length() > allowed) {
            str = str.substring(0, snapTextBoundary(str, allowed, false));
        }

        String before = value.substring(0, cursor);
        String after = value.substring(cursor);
        value = before + str + after;
        caretAtLineStart = false;
        cursor += str.length();
        selectionAnchor = cursor;
        clearSelection();
        clampScroll();
        getRenderer().text.clear();
        dispatchInputEvent(inputType, str);
    }

    private String normalizeInsertedText(String str) {
        if (supportsMultilineInput()) {
            return str.replace("\r\n", "\n").replace('\r', '\n');
        }
        return str.replace("\r", "").replace("\n", "");
    }

    private static int snapTextBoundary(String text, int offset, boolean forward) {
        if (offset <= 0 || offset >= text.length() || !Character.isLowSurrogate(text.charAt(offset))
                || !Character.isHighSurrogate(text.charAt(offset - 1))) return offset;
        return forward ? offset + 1 : offset - 1;
    }

    public void moveCursor(int offset) {
        moveCursor(offset, false);
    }

    public void moveCursor(int offset, boolean keepSelection) {
        ensureValue();
        int target = clamp(cursor + offset, 0, value.length());
        applyNavigationMove(snapTextBoundary(value, target, offset > 0), keepSelection, false);
    }

    /**
     * 光标移动到当前行首（多行）或文本开头（单行），对应浏览器 Home 键。
     */
    public void moveCursorToHome(boolean keepSelection) {
        ensureValue();
        applyNavigationMove(lineStartIndex(), keepSelection, true);
    }

    /**
     * 光标移动到当前行尾（多行）或文本末尾（单行），对应浏览器 End 键。
     */
    public void moveCursorToEnd(boolean keepSelection) {
        ensureValue();
        applyNavigationMove(lineEndIndex(), keepSelection, false);
    }

    /**
     * 光标按视觉行上下移动（多行），保持视觉列（以字符宽度度量），对应浏览器 ↑/↓ 键。
     * 单行输入控件不消费该操作（浏览器单行 input 的 ↑/↓ 为 no-op）。
     */
    public void moveCursorByLine(int delta, boolean keepSelection) {
        if (!supportsMultilineInput() || delta == 0) return;
        ensureValue();

        var layout = controlTextLayout();
        WrappedText wrapped = layout.wrapped();
        List<String> lines = wrapped.lines();
        int[] starts = wrapped.starts();
        if (lines.isEmpty()) return;

        int line = layout.lineAt(cursor, caretAtLineStart);
        int targetLine = clamp(line + delta, 0, lines.size() - 1);
        if (targetLine == line) return;

        int columnStart = starts[line];
        int column = clamp(cursor - columnStart, 0, lines.get(line).length());
        double currentX = layout.align(line) + layout.xAt(line, column);

        int best = layout.advances().get(targetLine).offsetAt(currentX - layout.align(targetLine));
        applyNavigationMove(starts[targetLine] + best, keepSelection, best == 0);
    }

    private String controlLayoutContent;
    private long controlLayoutKey;
    private ControlTextLayout controlTextLayout;

    /** Shared by control painting, caret navigation, hit testing and scroll extent measurement. */
    protected final ControlTextLayout controlTextLayout() {
        String content = getRenderText();
        if ("password".equalsIgnoreCase(getAttribute("type")) && !supportsMultilineInput()) {
            content = "*".repeat(content.length());
        }
        var layout = getLayout();
        long key = layout.layoutDependency() * 31 + layout.textDependency();
        key = key * 31 + Font.getMetricsRevision();
        if (controlTextLayout != null && key == controlLayoutKey && content.equals(controlLayoutContent)) {
            return controlTextLayout;
        }
        Text text = Text.of(this);
        double width = Box.of(this).innerSize().width();
        Text run = content.equals(text.content) ? text : controlTextRun(text, content);
        WrappedText wrapped = AuiLayoutBridge.glyphs(this, run).wrapAtWidth(width);
        var advances = new ArrayList<TextFlowGeometry.Advances>(wrapped.lines().size());
        double[] alignment = new double[wrapped.lines().size()];
        for (int i = 0; i < wrapped.lines().size(); i++) {
            String line = wrapped.lines().get(i);
            double lineWidth = Text.measureLine(text, line);
            advances.add(TextFlowGeometry.Advances.measure(text, line, lineWidth));
            alignment[i] = line.isEmpty() || lineWidth > width ? 0 : TextMetrics.computeAlignedX(text, width, lineWidth, i == 0);
        }
        controlLayoutContent = content;
        controlLayoutKey = layout.layoutDependency() * 31 + layout.textDependency();
        controlLayoutKey = controlLayoutKey * 31 + Font.getMetricsRevision();
        return controlTextLayout = new ControlTextLayout(content, wrapped, List.copyOf(advances), alignment);
    }

    /** A paint fragment or masked value must never replace the cached layout input. */
    protected static Text controlTextRun(Text base, String content) {
        Text run = TextMetrics.cloneTextForSegment(base, content, Color.BLACK);
        run.textIndent = base.textIndent;
        return run;
    }

    /** Selection, glyphs and caret use the same measured line origins and advances. */
    protected final void drawMultilineText(PoseStack poseStack, Rect rect, boolean showCaret) {
        var layout = controlTextLayout();
        var wrapped = layout.wrapped();
        Text paint = controlTextRun(Text.of(this), layout.content());
        Position origin = rect.getContentPosition();
        double baseX = origin.x - scrollLeft;
        double baseY = origin.y - getScrollTop();
        Color color = new Color(Text.getFontColor(this));
        boolean selected = canSelectText() && hasSelection();
        for (int line = 0; line < wrapped.lines().size(); line++) {
            String content = wrapped.lines().get(line);
            if (content.isEmpty()) continue;
            double x = baseX + layout.align(line);
            double y = baseY + line * paint.lineHeight;
            int start = wrapped.starts()[line];
            int lo = Math.max(0, selMin() - start);
            int hi = Math.min(content.length(), selMax() - start);
            if (!selected || lo >= hi) {
                paint.content = content;
                paint.color = color;
                FontDrawer.drawFont(poseStack, paint, new Position(x, y));
                continue;
            }
            lo = snapTextBoundary(content, lo, false);
            hi = snapTextBoundary(content, hi, true);
            double left = x + layout.xAt(line, lo);
            double right = x + layout.xAt(line, hi);
            Graph.drawFillRect(PoseMatrices.of(poseStack), (float) left, (float) y,
                    (float) right, (float) (y + paint.lineHeight), Text.getSelectionColor(this));
            if (lo > 0) {
                paint.content = content.substring(0, lo);
                paint.color = color;
                FontDrawer.drawFont(poseStack, paint, new Position(x, y));
            }
            paint.content = content.substring(lo, hi);
            paint.color = new Color("#FFFFFF");
            FontDrawer.drawFont(poseStack, paint, new Position(left, y));
            if (hi < content.length()) {
                paint.content = content.substring(hi);
                paint.color = color;
                FontDrawer.drawFont(poseStack, paint, new Position(right, y));
            }
        }
        if (!showCaret || !Element.isElementFocusing(this)) return;
        int line = layout.lineAt(cursor, caretAtLineStart);
        float x = (float) (baseX + layout.align(line) + layout.xAt(line, cursor - wrapped.starts()[line]));
        float y = (float) (baseY + line * paint.lineHeight);
        Graph.drawCursor(PoseMatrices.of(poseStack), x, y, (float) paint.lineHeight, color.getValue(), lastBlinkTime);
    }

    protected record ControlTextLayout(String content, WrappedText wrapped,
            List<TextFlowGeometry.Advances> advances, double[] alignment) {
        public double xAt(int line, int offset) { return advances.get(line).xAt(offset); }
        public double align(int line) { return alignment[line]; }
        public int lineAt(int offset, boolean atLineStart) {
            int line = 0;
            while (line + 1 < wrapped.lines().size()
                    && offset > wrapped.starts()[line] + wrapped.lines().get(line).length()) line++;
            if (atLineStart && line + 1 < wrapped.lines().size() && offset == wrapped.starts()[line + 1]) line++;
            return line;
        }
    }

    @HideFromJS
    public Size measureControlScrollContent() {
        var wrapped = controlTextLayout().wrapped();
        return new Size(wrapped.width(), wrapped.height(Text.of(this).lineHeight));
    }

    private int lineStartIndex() {
        if (!supportsMultilineInput()) return 0;
        var layout = controlTextLayout();
        return layout.wrapped().starts()[layout.lineAt(cursor, caretAtLineStart)];
    }

    private int lineEndIndex() {
        if (!supportsMultilineInput()) return value.length();
        var layout = controlTextLayout();
        int line = layout.lineAt(cursor, caretAtLineStart);
        return layout.wrapped().starts()[line] + layout.wrapped().lines().get(line).length();
    }

    private void applyNavigationMove(int target, boolean keepSelection, boolean atLineStart) {
        ensureValue();
        target = clamp(target, 0, value.length());
        if (keepSelection && !hasSelection()) {
            selectionAnchor = cursor;
        }
        cursor = target;
        caretAtLineStart = atLineStart;
        if (keepSelection) {
            selectionStart = selectionAnchor;
            selectionEnd = cursor;
            updateSelectionDirection();
        } else {
            selectionAnchor = cursor;
            clearSelection();
        }
        clampScroll();
    }

    public boolean deleteBackward() {
        ensureValue();
        if (hasSelection()) {
            if (!dispatchBeforeInputEvent("deleteContentBackward", null)) return false;
            pushUndoState();
            sliceText(selMin(), selMax(), "deleteContentBackward");
            return true;
        }
        if (cursor <= 0) return false;
        if (!dispatchBeforeInputEvent("deleteContentBackward", null)) return false;
        pushUndoState();
        sliceText(cursor - 1, cursor, "deleteContentBackward");
        return true;
    }

    public boolean deleteForward() {
        ensureValue();
        if (hasSelection()) {
            if (!dispatchBeforeInputEvent("deleteContentForward", null)) return false;
            pushUndoState();
            sliceText(selMin(), selMax(), "deleteContentForward");
            return true;
        }
        if (cursor >= value.length()) return false;
        if (!dispatchBeforeInputEvent("deleteContentForward", null)) return false;
        pushUndoState();
        sliceText(cursor, cursor + 1, "deleteContentForward");
        return true;
    }

    public void sliceText(int start, int end) {
        sliceText(start, end, "deleteContentBackward");
    }

    /**
     * 删除 [start, end) 区间并派发 {@code input}。调用方负责先派发可取消的
     * {@code beforeinput}（取消时不得走到这里），本方法自己完成值变更与派发，
     * 与 {@link #insertText(String)} 保持一致——删除同样是值变更，浏览器每次都会发
     * {@code input}（issue #142：重构时删除路径漏了这次派发，受控输入拿到旧值）。
     */
    private void sliceText(int start, int end, String inputType) {
        ensureValue();
        if (start < 0) start = 0;
        if (end > value.length()) end = value.length();
        if (start >= end) return;
        start = snapTextBoundary(value, start, false);
        end = snapTextBoundary(value, end, true);

        String before = value.substring(0, start);
        String after = value.substring(end);
        value = before + after;
        caretAtLineStart = false;
        cursor = start;
        selectionAnchor = cursor;
        clearSelection();
        clampScroll();
        getRenderer().text.clear();
        dispatchInputEvent(inputType, null);
    }

    public boolean undo() {
        if (!canEditText()) return false;
        if (undoStack.isEmpty()) return false;
        if (!dispatchBeforeInputEvent("historyUndo", null)) return false;
        TextState state = undoStack.pop();
        restoringUndo = true;
        try {
            value = state.value;
            caretAtLineStart = false;
            cursor = clamp(state.cursor, 0, value.length());
            selectionStart = clamp(state.selectionStart, 0, value.length());
            selectionEnd = clamp(state.selectionEnd, 0, value.length());
            selectionAnchor = clamp(state.selectionAnchor, 0, value.length());
            selectionDirection = normalizeSelectionDirection(state.selectionDirection);
            clampScroll();
            getRenderer().text.clear();
            dispatchInputEvent("historyUndo", null);
        } finally {
            restoringUndo = false;
        }
        return true;
    }

    protected void dispatchInputEvent(String inputType, String data) {
        Event.InputEvent event = new Event.InputEvent(this, "input", true, inputType, data);
        event.isComposing = composing;
        Event.markTrustedFromCurrentDispatch(event);
        Event.tiggerEvent(event);
    }

    protected boolean dispatchBeforeInputEvent(String inputType, String data) {
        Event.InputEvent event = new Event.InputEvent(this, "beforeinput", true, inputType, data);
        event.cancelable = true;
        event.isComposing = composing;
        Event.markTrustedFromCurrentDispatch(event);
        Event.tiggerEvent(event);
        return !event.defaultPrevented;
    }

    protected void dispatchChangeEvent() {
        Event event = new Event(this, "change", true);
        Event.markTrustedFromCurrentDispatch(event);
        Event.tiggerEvent(event);
    }

    protected void pushUndoState() {
        if (restoringUndo) return;
        ensureValue();
        TextState current = new TextState(value, cursor, selectionStart, selectionEnd, selectionAnchor, selectionDirection);
        TextState top = undoStack.peek();
        if (top != null && top.equals(current)) return;
        undoStack.push(current);
        while (undoStack.size() > MAX_UNDO_STACK) {
            undoStack.removeLast();
        }
    }

    protected void locateCursor(double mouseOffsetX, double mouseOffsetY) {
        Box box = Box.of(this);
        var layout = controlTextLayout();
        int line = 0;
        if (supportsMultilineInput()) {
            double lineHeight = Text.of(this).lineHeight;
            if (lineHeight <= 0) lineHeight = Size.DEFAULT_LINE_HEIGHT;
            double y = mouseOffsetY - box.getBorderTop() - box.getPaddingTop() + getScrollTop();
            line = clamp((int) Math.floor(y / lineHeight), 0, layout.wrapped().lines().size() - 1);
        }
        double x = mouseOffsetX - box.getBorderLeft() - box.getPaddingLeft() + scrollLeft - layout.align(line);
        int offset = layout.wrapped().starts()[line] + layout.advances().get(line).offsetAt(x);
        cursor = snapTextBoundary(value, offset, false);
        caretAtLineStart = cursor == layout.wrapped().starts()[line];
        clampScroll();
    }

    /**
     * 单行输入文字的水平起点（相对内容区左缘）：整行放得下时应用 text-align/text-indent
     * （RTL 由 computeAlignedX 的 start/end 映射处理），溢出时按浏览器左对齐可见区，
     * 保证渲染（Input.drawTextInput）与光标映射（locateCursor）使用同一套偏移。
     */
    protected double resolveTextAlignX(String content) {
        if (content == null || content.isEmpty()) return 0;
        double lineWidth = Size.measureText(this, content);
        double contentWidth = Math.max(0, Box.of(this).innerSize().width());
        if (lineWidth > contentWidth) return 0;
        return TextMetrics.computeAlignedX(Text.of(this), contentWidth, lineWidth, true);
    }

    private void updateSelectionDirection() {
        if (selectionStart == selectionEnd) selectionDirection = "none";
        else selectionDirection = selectionEnd < selectionStart ? "backward" : "forward";
    }

    protected void clampScroll() {
        var layout = controlTextLayout();
        var wrapped = layout.wrapped();
        cursor = snapTextBoundary(value, clamp(cursor, 0, layout.content().length()), false);
        int line = layout.lineAt(cursor, caretAtLineStart);
        double cursorX = layout.align(line) + layout.xAt(line, cursor - wrapped.starts()[line]);
        Size visibleSize = Box.of(this).innerSize();
        double visibleWidth = Math.max(0, visibleSize.width());
        scrollWidth = wrapped.width();
        double desiredScrollLeft = scrollLeft;
        if (cursorX < desiredScrollLeft) desiredScrollLeft = cursorX;
        else if (cursorX > desiredScrollLeft + visibleWidth) desiredScrollLeft = cursorX - visibleWidth + 2;
        setTextScrollLeftImmediate(desiredScrollLeft);

        if (supportsMultilineInput()) {
            double lineHeight = Text.of(this).lineHeight;
            double cursorY = line * lineHeight;
            double visibleHeight = Math.max(0, visibleSize.height());
            scrollHeight = wrapped.height(lineHeight);
            double desiredScrollTop = scrollTop;
            if (cursorY < desiredScrollTop) desiredScrollTop = cursorY;
            else if (cursorY + lineHeight > desiredScrollTop + visibleHeight) {
                desiredScrollTop = cursorY + lineHeight - visibleHeight + 2;
            }
            setTextScrollTopImmediate(desiredScrollTop);
        }
        addDirtyFlags(Drawer.REPAINT);
    }

    protected final void setTextScrollLeftImmediate(double value) {
        double visibleWidth = Math.max(0, Box.of(this).innerSize().width());
        double maxScrollLeft = Math.max(0, scrollWidth - visibleWidth);
        double clamped = Math.max(0, Math.min(maxScrollLeft, value));
        scrollLeft = clamped;
        targetScrollLeft = clamped;
    }

    protected final void setTextScrollTopImmediate(double value) {
        double visibleHeight = Math.max(0, Box.of(this).innerSize().height());
        double maxScrollTop = Math.max(0, scrollHeight - visibleHeight);
        double clamped = Math.max(0, Math.min(maxScrollTop, value));
        scrollTop = clamped;
        targetScrollTop = clamped;
    }

    protected String getRenderText() {
        ensureValue();
        return value;
    }

    protected void drawSingleLineSelection(PoseStack poseStack, Rect rectRenderer, String renderText, float drawY, double lineHeight) {
        if (!canSelectText()) return;
        if (!hasSelection()) return;
        int min = clamp(selMin(), 0, renderText.length());
        int max = clamp(selMax(), 0, renderText.length());
        if (min >= max) return;

        Position contentPos = rectRenderer.getContentPosition();
        var layout = controlTextLayout();
        double alignX = layout.align(0);
        double startX = alignX + layout.xAt(0, min) - scrollLeft;
        double endX = alignX + layout.xAt(0, max) - scrollLeft;

        float x0 = (float) (contentPos.x + startX);
        float x1 = (float) (contentPos.x + endX);
        float y0 = drawY;
        float y1 = y0 + (float) lineHeight;
        Graph.drawFillRect(PoseMatrices.of(poseStack), x0, y0, x1, y1, Text.getSelectionColor(this));
    }

    protected void drawSingleLineCursor(PoseStack poseStack, String renderText, float drawX, float drawY, float lineHeight) {
        if (!Element.isElementFocusing(this)) return;
        double cursorXOffset = controlTextLayout().xAt(0, Math.min(cursor, renderText.length()));
        float renderX = (float) (drawX + cursorXOffset);
        Graph.drawCursor(PoseMatrices.of(poseStack), renderX, drawY, lineHeight, Text.getFontColor(this), this.lastBlinkTime);
    }

    protected int clamp(int value, int min, int max) {
        if (value < min) return min;
        return Math.min(value, max);
    }

    @Override
    public void tick() {
        if (!Objects.equals(cachedValue, value) && value != null) {
            cachedValue = value;
            getRenderer().text.clear();
            getLayout().size.clear();
            if (document != null) {
                document.markDirty(this, Drawer.RELAYOUT | Drawer.REPAINT);
                if (parentElement != null) {
                    parentElement.getLayout().size.clear();
                    document.markDirty(parentElement, Drawer.RELAYOUT | Drawer.REPAINT);
                }
            }
        }
    }

    @Override
    public boolean canFocus() {
        // HTML 语义：disabled 控件不可聚焦；readonly 仍可聚焦（可选中复制）。
        return !isDisabled();
    }

    protected record TextState(String value, int cursor, int selectionStart, int selectionEnd,
                               int selectionAnchor, String selectionDirection) {
    }
}
