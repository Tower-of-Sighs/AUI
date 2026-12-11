package com.sighs.apricityui.dom;

import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.dom.expander.ContainerExpander;
import com.sighs.apricityui.dom.expander.RecipeExpander;
import com.sighs.apricityui.element.Container;
import com.sighs.apricityui.element.AUIIngredient;
import com.sighs.apricityui.element.AUIItem;
import com.sighs.apricityui.element.AUIRecipe;
import com.sighs.apricityui.element.AUISlot;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Node;

/**
 * 文档刷新后的一次性扩展入口（Forge 实现）。
 * 容器展开为纯 DOM 逻辑，配方展开依赖 Minecraft 配方管理器。
 */
public final class ForgeDocumentExpander implements DocumentExpander {
    @Override
    public boolean applyAndReportChanges(Document document) {
        for (var element : document.getElements()) {
            if (element instanceof Container
                    || element instanceof AUIRecipe
                    || element instanceof AUISlot
                    || element instanceof AUIItem
                    || element instanceof AUIIngredient) {
                apply(document);
                return true;
            }
        }
        return false;
    }

    @Override
    public void apply(Document document) {
        if (document == null) return;
        String templatePath = document.getPath();
        try {
            SlotContentRules.normalizeTemplate(document);
        } catch (Exception e) {
            ApricityUI.LOGGER.warn("SlotContentRules normalization failed, template={}", templatePath, e);
        }
        try {
            ContainerExpander.expand(document);
        } catch (Exception e) {
            ApricityUI.LOGGER.warn("ContainerExpander failed, template={}", templatePath, e);
        }
        try {
            RecipeExpander.expand(document);
        } catch (Exception e) {
            ApricityUI.LOGGER.warn("RecipeExpander failed, template={}", templatePath, e);
        }
    }

    @Override
    public boolean supportsInnerHtmlBatch(Document document, Node parent) {
        // Slot/Ingredient replace siblings; Item validation can fail after a valid root.
        // Ordinary parents have no loader-specific runtime child constraints.
        return parent instanceof Element
                && !(parent instanceof AUISlot)
                && !(parent instanceof AUIIngredient)
                && !(parent instanceof AUIItem);
    }

    @Override
    public void validateRuntimeInsertion(Document document, Node parent, Node child) {
        SlotContentRules.validateRuntimeInsertion(parent, child);
    }

    @Override
    public void normalizeRuntimeChildren(Document document, Node parent) {
        SlotContentRules.normalizeRuntimeChildren(parent);
    }

    @Override
    public void restoreRequiredContent(Document document, Node parent) {
        SlotContentRules.restoreRequiredContent(parent);
    }
}
