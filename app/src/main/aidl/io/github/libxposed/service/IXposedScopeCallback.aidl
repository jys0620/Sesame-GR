// Copied from libxposed/service 102.0.0 (Apache-2.0). Keep this file ASCII-only.
package io.github.libxposed.service;

interface IXposedScopeCallback {
    oneway void onScopeRequestApproved(in List<String> approved) = 1;
    oneway void onScopeRequestFailed(String message) = 2;
}
