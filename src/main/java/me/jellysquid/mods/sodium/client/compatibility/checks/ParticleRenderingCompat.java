package me.jellysquid.mods.sodium.client.compatibility.checks;

import org.embeddedt.embeddium_integrity.MixinTaintDetector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Decides whether Embeddium's fast particle geometry path may replace vanilla's
 * {@code SingleQuadParticle.render}. The fast path cancels the vanilla method, so changes other mods make to that
 * method through mixins would silently stop working. When another mod targets the class, the vanilla
 * method is used instead.
 */
public final class ParticleRenderingCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("Embeddium-ParticleCompat");
    private static final String TARGET_CLASS = "net.minecraft.client.particle.SingleQuadParticle";

    private static volatile Boolean fastPathAllowed;

    private ParticleRenderingCompat() {
    }

    public static boolean isFastPathAllowed() {
        Boolean allowed = fastPathAllowed;
        if (allowed == null) {
            allowed = computeFastPathAllowed();
            fastPathAllowed = allowed;
        }
        return allowed;
    }

    private static boolean computeFastPathAllowed() {
        if (Boolean.getBoolean("embeddium.forceFastParticles")) {
            return true;
        }

        List<String> foreignMixins;

        try {
            foreignMixins = MixinTaintDetector.getForeignMixinsTargeting(TARGET_CLASS);
        } catch (Throwable t) {
            LOGGER.warn("Could not check for other mods modifying particle rendering, keeping the fast path", t);
            return true;
        }

        if (foreignMixins.isEmpty()) {
            return true;
        }

        LOGGER.info("Other mods modify {} ({}), so Embeddium's particle rendering optimization is disabled for compatibility. " +
                "Set -Dembeddium.forceFastParticles=true to keep it on anyway.", TARGET_CLASS, String.join(", ", foreignMixins));
        return false;
    }
}
