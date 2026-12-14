package com.sighs.apricityui.webapi;

import com.sighs.apricityui.element.Audio;
import com.sighs.apricityui.element.Canvas;
import com.sighs.apricityui.element.ContentEditable;
import com.sighs.apricityui.element.Div;
import com.sighs.apricityui.element.Img;
import com.sighs.apricityui.element.RichText;
import com.sighs.apricityui.element.Svg;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreateElementInitializationTest {

    @Test
    void createElementReturnsRegisteredElementsWithoutPrematureDomInit() {
        String registeredDivTag = "CREATE_ELEMENT_REGISTERED_DIV";
        Element.register(registeredDivTag, RegisteredDiv::new);
        Document document = TestDocumentFactory.createDocument();

        assertInstanceOf(Img.class, document.createElement("img"));
        assertInstanceOf(Canvas.class, document.createElement("canvas"));
        assertInstanceOf(Svg.class, document.createElement("svg"));
        assertInstanceOf(Audio.class, document.createElement("audio"));
        assertInstanceOf(RegisteredDiv.class, document.createElement(registeredDivTag));
    }

    @Test
    void contentEditableSetBeforeInsertionStillUpgradesRegisteredDiv() {
        String registeredDivTag = "CREATE_ELEMENT_EDITABLE_DIV";
        Element.register(registeredDivTag, RegisteredDiv::new);
        Document document = TestDocumentFactory.createDocument();

        Element rich = document.createElement(registeredDivTag);
        assertInstanceOf(RegisteredDiv.class, rich);
        rich.setAttribute("contenteditable", "true");
        Element attachedRich = document.body.appendChild(rich);
        assertInstanceOf(RichText.class, attachedRich);

        Element plain = document.createElement(registeredDivTag);
        assertInstanceOf(RegisteredDiv.class, plain);
        plain.setAttribute("contenteditable", "plaintext-only");
        Element attachedPlain = document.body.appendChild(plain);
        assertInstanceOf(ContentEditable.class, attachedPlain);
    }

    @Test
    void preInsertionAttributesParticipateInDomInitOnAttach() {
        String probeTag = "CREATE_ELEMENT_INIT_PROBE";
        Element.register(probeTag, InitProbeElement::new);
        Document document = TestDocumentFactory.createDocument();

        Element created = document.createElement(probeTag);
        InitProbeElement probe = assertInstanceOf(InitProbeElement.class, created);
        assertEquals(0, probe.initCount, "createElement must not invoke one-time DOM init before attributes are set");

        probe.setAttribute("data-token", "ready");
        probe.setAttribute("onclick", "void 0");
        Element attached = document.body.appendChild(probe);

        assertEquals(1, probe.initCount);
        assertEquals("ready", probe.seenToken);
        assertTrue(attached.EventListener.stream().anyMatch(record -> "click".equals(record.type())),
                "Pre-insertion onclick attribute must be installed during insertion init");
    }

    private static final class RegisteredDiv extends Div {
        RegisteredDiv(Document document, String tagName) {
            super(document, tagName);
        }
    }

    private static final class InitProbeElement extends Element {
        int initCount;
        String seenToken;

        InitProbeElement(Document document, String tagName) {
            super(document, tagName);
        }

        @Override
        protected void onInitFromDom(Element origin) {
            initCount++;
            seenToken = getAttribute("data-token");
        }
    }
}
