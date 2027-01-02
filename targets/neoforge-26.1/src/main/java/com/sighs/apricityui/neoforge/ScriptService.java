package com.sighs.apricityui.neoforge;

import com.sighs.apricityui.event.Event;
import com.sighs.apricityui.script.ApricityJS;
import com.sighs.apricityui.script.ApricityScriptSupport;
import com.sighs.apricityui.script.KubeJS;
import com.sighs.apricityui.spi.AuiScriptService;
import com.sighs.apricityui.startup.StartupContext;
import net.neoforged.fml.ModList;

/**
 * NeoForge 26.1 script bridge backed by Rhino. KubeJS bindings are registered
 * through the optional KubeJS plugin when KubeJS is present.
 *
 * <p>Rhino is optional, so a production instance may have
 * no Rhino provider at all. {@link ApricityJS} cannot even be class-loaded in
 * that case (its method bodies reference Rhino types), so every entry point is
 * guarded by {@link ApricityScriptSupport#rhinoAvailable()} — without Rhino the
 * page renders normally and only its scripts are skipped.</p>
 */
public final class ScriptService implements AuiScriptService {
    public static final ScriptService INSTANCE = new ScriptService();

    @Override
    public void eval(String code, Event event, String source) {
        if (!ApricityScriptSupport.rhinoAvailable()) return;
        ApricityJS.eval(code, event, source);
    }

    @Override
    public void evalGlobal(String code, String documentUuid) {
        if (!ApricityScriptSupport.rhinoAvailable()) return;
        ApricityJS.evalGlobal(code, documentUuid);
    }

    @Override
    public void startupPhase(StartupContext context) {
        if (ModList.get().isLoaded("kubejs")) {
            KubeJS.fireStartup(context);
        }
    }

    @Override
    public void reload() {
        if (!ApricityScriptSupport.rhinoAvailable()) return;
        ApricityJS.reload();
    }

    @Override
    public void warmUp() {
        if (!ApricityScriptSupport.rhinoAvailable()) return;
        ApricityJS.warmUp();
    }
}
