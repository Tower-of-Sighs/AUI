package com.sighs.apricityui.style;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.init.Window;
import com.sighs.apricityui.layout.LayoutInvalidation;
import com.sighs.apricityui.parser.CSS;
import com.sighs.apricityui.util.TextMetrics;
import com.sighs.apricityui.webapi.TestDocumentFactory;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverflowWrapStyleTest {
    @Test
    void validAliasesShareCascadeOrderAndPriority() {
        var rules = new HashMap<String, Map<String, CSS.Declaration>>();
        CSS.readCSS("""
                .wrap { overflow-wrap: normal; WORD-WRAP: anywhere !important; overflow-wrap: break-word }
                .valid { word-wrap: break-word; overflow-wrap: break-all !important }
                """, rules, "test://overflow-wrap.css");
        assertFalse(rules.get(".wrap").containsKey("word-wrap"));
        assertEquals("break-word", rules.get(".valid").get("overflow-wrap").value());
        Style style = new Style();
        style.mergeCascade(rules.get(".wrap"), "word-wrap: normal");
        assertEquals("anywhere", style.overflowWrap);
        style.mergeCascade(rules.get(".wrap"), "overflow-wrap: normal !important; word-wrap: break-word !important");
        assertEquals("break-word", style.overflowWrap);
        style.merge("overflow-wrap: ANYWHERE; word-wrap: invalid");
        assertEquals("anywhere", style.overflowWrap);
    }

    @Test
    void scriptAliasesReadWriteAndRemoveTheSameDeclaration() {
        Element element = TestDocumentFactory.createDocument().createElement("div");
        assertTrue(Arrays.asList(element.getSupportedInlineStylePropertyNames()).contains("word-wrap"));
        Style inline = element.getStyle();
        inline.setProperty("wordWrap", "anywhere", "important");
        assertEquals("anywhere", inline.getPropertyValue("overflow-wrap"));
        assertEquals("important", inline.getPropertyPriority("overflowWrap"));
        inline.setProperty("overflow-wrap", "not-a-keyword");
        assertEquals("anywhere", new Window().getComputedStyle(element).getPropertyValue("word-wrap"));
        inline.setProperty("overflowWrap", "break-word");
        assertEquals(1, inline.getLength());
        assertEquals("break-word", element.getComputedStyle().get("wordWrap"));
        assertEquals("break-word", inline.removeProperty("word-wrap"));
        assertEquals("normal", element.getComputedStyle().overflowWrap);
    }

    @Test
    void inheritedChangeInvalidatesTextAndLayoutAndReachesCopiedRuns() {
        Document document = TestDocumentFactory.createDocument();
        Element parent = document.createElement("div");
        Element child = document.createElement("span");
        document.body.appendChild(parent);
        parent.appendChild(child);
        child.setTextContent("example");
        document.commitStyleRecalc();
        Style before = child.getComputedStyle();
        assertEquals("normal", Text.of(child).overflowWrap);
        long textVersion = child.getLayout().textDependency();
        parent.setInlineStyleProperty("word-wrap", "anywhere");
        document.commitStyleRecalc();
        Style after = child.getComputedStyle();
        assertEquals("anywhere", after.overflowWrap);
        assertTrue(LayoutInvalidation.motionAffectsLayout(before, after));
        assertNotEquals(textVersion, child.getLayout().textDependency());
        Text run = new Text();
        TextMetrics.copyTextForRun(Text.of(child), run);
        assertEquals("anywhere", run.overflowWrap);
        child.setAttribute("style", "--wrap: BREAK-WORD; overflow-wrap: var(--wrap)");
        assertEquals("break-word", child.getComputedStyle().overflowWrap);
        child.setAttribute("style", "word-wrap: var(--missing)");
        assertEquals("anywhere", child.getComputedStyle().overflowWrap);
        child.setAttribute("style", "word-wrap: initial");
        assertEquals("normal", child.getComputedStyle().overflowWrap);
        child.setAttribute("style", "overflow-wrap: unset");
        assertEquals("anywhere", child.getComputedStyle().overflowWrap);
    }

    @Test
    void textareaDefaultYieldsToExplicitAuthorRules() {
        Document document = TestDocumentFactory.createDocument();
        document.body.setAttribute("style", "overflow-wrap: anywhere");
        Element textarea = document.createElement("textarea");
        document.body.appendChild(textarea);
        assertEquals("break-word", textarea.getComputedStyle().overflowWrap);
        assertEquals("pre-wrap", textarea.getComputedStyle().whiteSpace);
        textarea.setInlineStyleProperty("overflow-wrap", "normal");
        assertEquals("normal", textarea.getComputedStyle().overflowWrap);
        textarea.setInlineStyleProperty("word-wrap", "inherit");
        assertEquals("anywhere", textarea.getComputedStyle().overflowWrap);
        textarea.setInlineStyleProperty("word-wrap", "revert");
        assertEquals("break-word", textarea.getComputedStyle().overflowWrap);
        textarea.setInlineStyleProperty("word-wrap", "initial");
        assertEquals("normal", textarea.getComputedStyle().overflowWrap);
        textarea.removeInlineStyleProperty("overflow-wrap");
        assertEquals("break-word", textarea.getComputedStyle().overflowWrap);
    }
}
