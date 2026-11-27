// Copied from libxposed/service 102.0.0 (Apache-2.0). Keep this file ASCII-only.
package io.github.libxposed.service;

/**
 * Callback for asynchronous hot reload completion.
 */
interface IHotReloadCallback {
    /**
     * @param status  one of IXposedService.HOT_RELOAD_*
     * @param message diagnostic message, null when the old module rejected the reload
     */
    oneway void onHotReloadResult(int status, String message) = 1;
}
