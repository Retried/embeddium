package org.embeddedt.embeddium.impl.gametest.tests;

import org.embeddedt.embeddium.api.service.FlawlessFramesService;

import java.util.function.Consumer;
import java.util.function.Function;

public class TestFlawlessFramesService implements FlawlessFramesService {
    /**
     * Switches flawless frames for automated tests, or null outside of them. Lets a test turn them off for a while,
     * e.g. to check something flawless frames disable (GPU occlusion culling).
     */
    static volatile Consumer<Boolean> controller;

    @Override
    public void acceptController(Function<String, Consumer<Boolean>> controller) {
        // Read the property here instead of TestRegistry.IS_AUTOMATED_TEST_RUN: this service is loaded in normal play,
        // and touching TestRegistry would run its static initializer, which registers the embeddium:gametests
        // network channel. Servers without Embeddium then rejected the connection ("mismatched mod list").
        if (Boolean.getBoolean("embeddium.runAutomatedTests")) {
            TestFlawlessFramesService.controller = controller.apply("embeddium");
            TestFlawlessFramesService.controller.accept(true);
        }
    }
}
