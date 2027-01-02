package com.sighs.apricityui.element;

import com.sighs.apricitytext.api.TextLine;
import com.sighs.apricityui.layout.TextFlowGeometry;
import com.sighs.apricitytext.api.Caret;
import com.sighs.apricitytext.api.Constraints;
import com.sighs.apricitytext.api.DeleteDirection;
import com.sighs.apricitytext.api.DisplayOptions;
import com.sighs.apricitytext.api.HitMode;
import com.sighs.apricitytext.api.LayoutResult;
import com.sighs.apricitytext.api.Paragraph;
import com.sighs.apricitytext.api.Range;
import com.sighs.apricitytext.api.Selection;
import com.sighs.apricitytext.spi.BoundaryAnalyzer;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.FontDrawer;
import java.lang.ref.WeakReference;
import com.sighs.apricityui.layout.Box;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.layout.Size;
import com.mojang.blaze3d.vertex.PoseStack;
import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.parser.Color;
import com.sighs.apricityui.render.Drawer;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.event.Event;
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

        if (name.equals("value")) {
            ensureValue();
            cursor = Math.min(cursor, value.length());
            selectionAnchor = cursor;
            clearSelection();
            undoStack.clear();
            getRenderer().text.clear();
        }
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
        var safe = replacementRange(start, end);
        int safeStart = start <= end ? safe.start() : safe.end();
        int safeEnd = start <= end ? safe.end() : safe.start();
        selectionStart = safeStart;
        selectionEnd = safeEnd;
        selectionDirection = normalizeSelectionDirection(direction);
        selectionAnchor = "backward".equals(selectionDirection) ? safeEnd : safeStart;
        cursor = safeEnd;
        resetNavigation();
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
        Range safe = replacementRange(start, end);
        int safeStart = safe.start();
        int safeEnd = safe.end();
        resetNavigation();
        String normalized = normalizeInsertedText(replacement == null ? "" : replacement);
        if (!dispatchBeforeInputEvent("insertReplacementText", normalized)) return;
        pushUndoState();
        value = value.substring(0, safeStart) + normalized + value.substring(safeEnd);
        int nextStart = safeStart;
        int nextEnd = safeStart + normalized.length();
        if ("select".equalsIgnoreCase(selectionMode)) {
            selectionStart = nextStart;
            selectionEnd = nextEnd;
            selectionDirection = "forward";
            cursor = nextEnd;
        } else if ("start".equalsIgnoreCase(selectionMode)) {
            cursor = nextStart;
            clearSelection();
        } else if ("end".equalsIgnoreCase(selectionMode)) {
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
        Range replace = hasSelection() ? replacementRange(selMin(), selMax()) : replacementRange(cursor, cursor);
        int allowed = maxLength - (value.length() - replace.length());
        if (allowed <= 0) return;
        if (str.length() > allowed) {
            var edits = BoundaryAnalyzer.unicode17().analyze(str).edits();
            int end = edits.contains(allowed) ? allowed : edits.previous(allowed);
            if (end <= 0) return;
            str = str.substring(0, end);
        }
        if (!dispatchBeforeInputEvent(inputType, str)) return;
        pushUndoState();
        value = value.substring(0, replace.start()) + str + value.substring(replace.end());
        cursor = replace.start() + str.length();
        resetNavigation();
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

    public void moveCursor(int offset) {
        moveCursor(offset, false);
    }

    private Caret.Affinity affinity = Caret.Affinity.DOWNSTREAM;
    private double preferredX = Double.NaN;
    private LayoutResult valueLayout;
    private WeakReference<String> lastValue = new WeakReference<>(null);
    private boolean masked;
    private double lastWidth;
    private Text lastFace;
    private Size controlSize;

    private void resetNavigation() {
        affinity = Caret.Affinity.DOWNSTREAM;
        preferredX = Double.NaN;
    }

    protected final Caret caret() {
        return new Caret(clamp(cursor, 0, value.length()), affinity);
    }

    /** Actual editable value only. A placeholder never participates in caret positioning. */
    @HideFromJS
    public final LayoutResult controlLayout() {
        String content = getRenderText();
        boolean password = !supportsMultilineInput() && "password".equalsIgnoreCase(getAttribute("type"));
        Text text = Text.of(this);
        double width = Math.max(0, Box.of(this).innerSize().width());
        boolean same = lastValue.get() == content && password == masked;
        if (same && valueLayout != null && width == lastWidth
                && valueLayout.prepared().fontRevision() == Font.getMetricsRevision()
                && lastFace == text) return valueLayout;
        var style = AuiTextLayout.style(text, true);
        if (!same) resetNavigation();
        if (password) {
            var stops = BoundaryAnalyzer.unicode17().analyze(content).edits();
            valueLayout = AuiTextLayout.masked(style, content.length(), stops, width);
        } else {
            valueLayout = AuiTextLayout.of(text).layout(Paragraph.plain(style, content),
                    Constraints.width(width), DisplayOptions.ALL);
        }
        controlSize = new Size(valueLayout.measurement().width(), valueLayout.measurement().height());
        lastFace = text;
        lastValue = new WeakReference<>(content);
        lastWidth = width;
        masked = password;
        return valueLayout;
    }

    @HideFromJS
    public final LayoutResult placeholderLayout() {
        return AuiTextLayout.layout(Text.of(this), placeholder, Constraints.width(Math.max(0, Box.of(this).innerSize().width())),
                DisplayOptions.ALL);
    }

    /** @deprecated Use controlLayout() for the value and placeholderLayout() for the hint. */
    @Deprecated
    protected final ControlTextLayout controlTextLayout() {
        var result = controlLayout();
        return new ControlTextLayout(result.prepared().paragraph().text(), new Text.WrappedText(result),
                result.lines().stream().map(TextFlowGeometry.Advances::of).toList(),
                result.lines().stream().mapToDouble(line -> line.x()).toArray());
    }

    @Deprecated
    protected record ControlTextLayout(String content, Text.WrappedText wrapped,
                                       List<TextFlowGeometry.Advances> advances, double[] alignment) {
        public double xAt(int line, int offset) { return advances.get(line).xAt(offset); }
        public double align(int line) { return alignment[line]; }
    }

    @Deprecated
    protected List<String> splitLines(String text) {
        return new ArrayList<>(AuiTextLayout.renderedLines(AuiTextLayout.singleLine(Text.of(this), text)));
    }

    @Deprecated
    protected int[] buildLineStarts(List<String> lines) {
        if (lines.isEmpty()) return new int[0];
        return AuiTextLayout.singleLine(Text.of(this), String.join("\n", lines)).lines().stream()
                .mapToInt(line -> line.start()).toArray();
    }

    @HideFromJS
    public Size measureControlScrollContent() {
        controlLayout();
        return controlSize;
    }

    public void moveCursor(int offset, boolean keepSelection) {
        var layout = controlLayout();
        Caret next = caret();
        while (offset != 0) {
            Caret step = offset < 0 ? layout.previous(next) : layout.next(next);
            if (step.equals(next)) break;
            next = step;
            offset -= Integer.signum(offset);
        }
        applyNavigationMove(next, keepSelection, false);
    }

    public void moveCursorToHome(boolean keepSelection) {
        applyNavigationMove(controlLayout().lineStart(caret()), keepSelection, false);
    }

    public void moveCursorToEnd(boolean keepSelection) {
        applyNavigationMove(controlLayout().lineEnd(caret()), keepSelection, false);
    }

    public void moveCursorByLine(int delta, boolean keepSelection) {
        if (!supportsMultilineInput() || delta == 0) return;
        var layout = controlLayout();
        if (Double.isNaN(preferredX)) preferredX = layout.caretRect(caret()).orElseThrow().x();
        applyNavigationMove(layout.moveVertical(caret(), delta, preferredX), keepSelection, true);
    }

    private void applyNavigationMove(Caret target, boolean keepSelection, boolean vertical) {
        if (!vertical) preferredX = Double.NaN;
        if (keepSelection && !hasSelection()) selectionAnchor = cursor;
        cursor = target.offset();
        affinity = target.affinity();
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

    private Range replacementRange(int start, int end) {
        int a = clamp(start, 0, value.length());
        int b = clamp(end, 0, value.length());
        var layout = controlLayout();
        if (a == b) {
            var edits = layout.prepared().boundaries().edits();
            int point = edits.contains(a) ? a : edits.next(a);
            return new Range(point, point);
        }
        return layout.deletionRange(new Selection(new Caret(a), new Caret(b)), DeleteDirection.FORWARD);
    }

    public boolean deleteBackward() { return delete(DeleteDirection.BACKWARD, "deleteContentBackward"); }
    public boolean deleteForward() { return delete(DeleteDirection.FORWARD, "deleteContentForward"); }

    private boolean delete(DeleteDirection direction, String inputType) {
        ensureValue();
        if (!canEditText()) return false;
        var range = hasSelection() ? replacementRange(selMin(), selMax()) : controlLayout().deletionRange(caret(), direction);
        if (range.length() == 0 || !dispatchBeforeInputEvent(inputType, null)) return false;
        pushUndoState();
        sliceText(range.start(), range.end(), inputType);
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

        var safe = replacementRange(start, end);
        start = safe.start();
        end = safe.end();
        resetNavigation();
        String before = value.substring(0, start);
        String after = value.substring(end);
        value = before + after;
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
        double x = mouseOffsetX - box.getBorderLeft() - box.getPaddingLeft() + scrollLeft;
        double y = mouseOffsetY - box.getBorderTop() - box.getPaddingTop() + getScrollTop();
        controlLayout().hitTest(x, y, HitMode.NEAREST_CARET).ifPresent(hit -> {
            cursor = hit.caret().offset();
            affinity = hit.caret().affinity();
            preferredX = Double.NaN;
        });
        clampScroll();
    }

    protected void locateCursor(double mouseOffsetX) { locateCursor(mouseOffsetX, 0); }

    @Deprecated
    protected double resolveTextAlignX(String content) {
        return AuiTextLayout.layout(Text.of(this), content, Constraints.width(Math.max(0, Box.of(this).innerSize().width())),
                DisplayOptions.ALL).lines().get(0).x();
    }

    private void updateSelectionDirection() {
        if (selectionStart == selectionEnd) selectionDirection = "none";
        else selectionDirection = selectionEnd < selectionStart ? "backward" : "forward";
    }

    protected void clampScroll() {
        var layout = controlLayout();
        cursor = clamp(cursor, 0, value.length());
        var pos = layout.caretRect(caret()).orElse(null);
        if (pos == null) return;
        Size viewport = Box.of(this).innerSize();
        scrollWidth = layout.measurement().width();
        double left = scrollLeft;
        if (pos.x() < left) left = pos.x();
        else if (pos.x() > left + viewport.width()) left = pos.x() - viewport.width() + 2;
        setTextScrollLeftImmediate(left);
        if (supportsMultilineInput()) {
            scrollHeight = layout.measurement().height();
            double top = scrollTop;
            if (pos.y() < top) top = pos.y();
            else if (pos.bottom() > top + viewport.height()) top = pos.bottom() - viewport.height() + 2;
            setTextScrollTopImmediate(top);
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

    @Deprecated
    protected void drawSingleLineSelection(PoseStack stack, Rect rect, String renderText, float drawY, double lineHeight) {
        if (!canSelectText() || !hasSelection()) return;
        drawSelection(stack, controlLayout(), replacementRange(selMin(), selMax()),
                rect.getContentPosition().x - scrollLeft, drawY);
    }

    @Deprecated
    protected void drawSingleLineCursor(PoseStack stack, String renderText, float drawX, float drawY, float lineHeight) {
        var layout = controlLayout();
        drawCaret(stack, layout, drawX - layout.lines().get(0).x(), drawY);
    }

    protected final void drawControlText(PoseStack stack, Rect rect, double top) {
        var layout = controlLayout();
        boolean hint = value.isEmpty() && !placeholder.isEmpty();
        double x = rect.getContentPosition().x - scrollLeft;
        double y = top - (supportsMultilineInput() ? getScrollTop() : 0);
        Text base = Text.of(this);
        var paint = hint ? placeholderLayout() : layout;
        int fontColor = hint ? 0xff888888 : Text.getFontColor(this);
        Range selected = !hint && hasSelection() && canSelectText() ? replacementRange(selMin(), selMax()) : null;
        if (selected != null) {
            drawSelection(stack, layout, selected, x, y);
        }
        for (var line : paint.visibleLines()) {
            for (var part : line.fragments()) {
                if (part.run() == null) continue;
                int start = part.displayRange().start();
                int end = part.displayRange().end();
                int lo = selected == null ? end : clamp(paint.prepared().displayOffset(selected.start(), false), start, end);
                int hi = selected == null ? end : clamp(paint.prepared().displayOffset(selected.end(), true), lo, end);
                drawSegment(stack, paint, line, base, start, lo, x, y, fontColor);
                drawSegment(stack, paint, line, base, lo, hi, x, y, 0xffffffff);
                drawSegment(stack, paint, line, base, hi, end, x, y, fontColor);
            }
        }
        drawCaret(stack, layout, x, y);
    }

    private void drawSelection(PoseStack stack, LayoutResult layout, Range selected, double x, double y) {
        Base.offsetPaintDepth(stack, 0.04f);
        for (var bounds : layout.selectionRects(selected)) {
            Graph.drawFillRect(PoseMatrices.of(stack), (float) (x + bounds.x()), (float) (y + bounds.y()),
                    (float) (x + bounds.right()), (float) (y + bounds.bottom()), Text.getSelectionColor(this));
        }
        Base.offsetPaintDepth(stack, 0.10f);
    }

    private void drawCaret(PoseStack stack, LayoutResult layout, double x, double y) {
        if (Element.isElementFocusing(this)) {
            layout.caretRect(caret()).ifPresent(pos -> Graph.drawCursor(PoseMatrices.of(stack), (float) (x + pos.x()),
                    (float) (y + pos.y()), (float) pos.height(), Text.getFontColor(this), lastBlinkTime));
        }
    }

    private void drawSegment(PoseStack stack, LayoutResult layout, TextLine line, Text base, int start, int end,
                             double x, double y, int color) {
        if (start >= end) return;
        int raw = layout.prepared().sourceRange(new Range(start, end)).start();
        var pos = layout.caretRect(new Caret(raw)).orElseThrow();
        Text text = TextMetrics.cloneTextForSegment(base, layout.prepared().displayText().substring(start, end), Color.BLACK);
        text.color = new Color(color);
        text.advances = TextFlowGeometry.Advances.slice(line, raw, pos.x());
        FontDrawer.drawFont(stack, text, new Position(x + pos.x(), y + pos.y()));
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
