package com.sighs.apricityui.element;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.render.Drawer;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.Rect;

import java.util.ArrayList;
import java.util.Objects;

/**
 * HTML {@code contenteditable} 属性的元素级实现。
 * <p>
 * 任何标签在 HTML 中声明 {@code contenteditable} 后，解析器会经
 * {@link Element#init(Element)} 把通用元素替换为本类（保留原 tagName，
 * 从而维持 {@code div} 等类型选择器与样式的语义）。编辑行为复用
 * {@link AbstractText} 的多行文本内核：点击定位光标、拖拽/Shift 选区、
 * 键盘编辑、剪贴板、撤销、IME、beforeinput/input/change 事件。
 * <p>
 * 语义为纯文本编辑（等价 {@code contenteditable="plaintext-only"}）：
 * 内容扁平化为一个字符串存于 {@code value}，初始化时子节点被吸收进
 * {@code innerText}（驱动布局与 JS 读取），不再保留可编辑区内的嵌套元素。
 * {@code contenteditable="false"} 时退化为纯展示，不聚焦、不可编辑、
 * 不可选择。
 */
public class ContentEditable extends AbstractText {
    private boolean contentEditableEnabled;

    public ContentEditable(Document document, String tagName) {
        super(document, tagName);
    }

    @Override
    protected boolean supportsMultilineInput() {
        return true;
    }

    @Override
    protected void onInitFromDom(Element origin) {
        super.onInitFromDom(origin);

        if (!hasAttribute("value") && (value == null || value.isEmpty())) {
            String inlineText = origin == null ? "" : origin.getTextContent();
            if (inlineText == null) inlineText = "";
            value = inlineText.replace("\r\n", "\n").replace('\r', '\n');
        }
        if (!hasAttribute("maxlength")) {
            // 浏览器 contenteditable 没有默认长度上限；无显式 maxlength 时不限制。
            maxLength = Integer.MAX_VALUE;
        }

        contentEditableEnabled = resolveContentEditableEnabled();

        // 扁平化：内容已并入 value，清掉子节点，防止子元素拥有独立的渲染节点
        // 与绘制叠加；innerText 与 value 对齐，驱动布局尺寸与 JS 文本读取。
        if (!childNodes.isEmpty()) {
            childNodes.clear();
            if (children == null) {
                children = new ArrayList<>();
            } else {
                children.clear();
            }
        }
        innerText = value == null ? "" : value;
        cursor = 0;
        selectionAnchor = cursor;
        clearSelection();
        getRenderer().text.clear();
    }

    @Override
    public void setAttribute(String name, String value) {
        super.setAttribute(name, value);
        syncContentEditableState(name);
    }

    @Override
    public void removeAttribute(String name) {
        super.removeAttribute(name);
        syncContentEditableState(name);
    }

    private void syncContentEditableState(String name) {
        if (!"contenteditable".equalsIgnoreCase(name)) return;
        contentEditableEnabled = resolveContentEditableEnabled();
        if (!contentEditableEnabled) {
            clearSelection();
        }
        getRenderer().text.clear();
        addDirtyFlags(Drawer.REPAINT);
    }

    private boolean resolveContentEditableEnabled() {
        if (!hasAttribute("contenteditable")) return false;
        String raw = getAttribute("contenteditable");
        return raw == null || !"false".equalsIgnoreCase(raw.trim());
    }

    /**
     * 是否声明为可编辑（对应浏览器 isContentEditable 语义）。
     */
    public boolean isContentEditable() {
        return contentEditableEnabled;
    }

    @Override
    public boolean canEditText() {
        return contentEditableEnabled;
    }

    @Override
    public boolean canSelectText() {
        return contentEditableEnabled && super.canSelectText();
    }

    @Override
    public boolean canFocus() {
        return contentEditableEnabled;
    }

    @Override
    public void tick() {
        super.tick();
        if (value != null && !Objects.equals(innerText, value)) {
            innerText = value;
        }
    }

    @Override
    public void setTextContent(String value) {
        super.setTextContent(value);
        String current = getTextContent();
        String normalized = current == null ? "" : current.replace("\r\n", "\n").replace('\r', '\n');
        this.value = normalized;
        cursor = Math.min(cursor, normalized.length());
        selectionAnchor = cursor;
        clearSelection();
        undoStack.clear();
        getRenderer().text.clear();
    }

    @Override
    public String getInnerText() {
        // The editor value is already its rendered plaintext representation.
        // Running it through normal block layout would collapse embedded newlines.
        return value == null ? "" : value;
    }

    @Override
    public void setInnerText(String value) {
        // This element intentionally implements contenteditable="plaintext-only".
        // Keep its editing value and the rendered legacy text in one flat buffer.
        setTextContent(value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n'));
    }

    @Override
    public void drawPhase(PoseStack poseStack, Base.RenderPhase phase) {
        Rect rectRenderer = Rect.of(this);
        if (phase == Base.RenderPhase.SHADOW) rectRenderer.drawShadow(poseStack);
        if (phase == Base.RenderPhase.BORDER) rectRenderer.drawBorder(poseStack);
        if (phase != Base.RenderPhase.BODY) return;

        rectRenderer.drawBody(poseStack);
        drawControlText(poseStack, rectRenderer, rectRenderer.getContentPosition().y);
    }

}
