package io.github.Dragon813.sesame.model.extensions;

import io.github.Dragon813.sesame.bridge.Lifetime;

public class TestRpc {
    public static void start(String broadcastFun, String broadcastData, String testType) {
        Lifetime.startTask("Sesame-TestRpc",
                () -> ExtensionsHandle.handleRequest(testType, broadcastFun, broadcastData));
    }
}
