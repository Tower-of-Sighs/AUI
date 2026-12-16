package com.sighs.apricityui.element;

import com.mojang.blaze3d.vertex.PoseStack;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.registry.annotation.ElementRegister;
import com.sighs.apricityui.render.Base;

@ElementRegister(Div.TAG_NAME)
public class Div extends Element {
    public static final String TAG_NAME = "DIV";

    public Div(Document document) {
        super(document, TAG_NAME);
    }

    protected Div(Document document, String tagName) {
        super(document, tagName);
    }

    @Override
    public void drawPhase(PoseStack poseStack, Base.RenderPhase phase) {
        super.drawPhase(poseStack, phase);
    }

    @Override
    public String toString() {
        return super.toString() + "(" + children.size() + ")";
    }
}
