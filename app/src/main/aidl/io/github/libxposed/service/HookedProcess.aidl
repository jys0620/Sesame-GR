// Copied from libxposed/service 102.0.0 (Apache-2.0). Field order must stay identical
// to the framework side. If the io.github.libxposed:service dependency is adopted later,
// delete the AIDL files in this directory to avoid duplicate class definitions.
// NOTE: keep this file ASCII-only, the AIDL compiler reads it with the platform charset.
package io.github.libxposed.service;

/**
 * Information about a process currently hooked by this module.
 */
parcelable HookedProcess {
    /** Running the currently installed module code. */
    const int TARGET_STATE_UP_TO_DATE = 0;
    /** Still running old code, can be hot reloaded. */
    const int TARGET_STATE_STALE = 1;
    /** Hot reload in progress. */
    const int TARGET_STATE_RELOADING = 2;
    /** Previous hot reload failed. */
    const int TARGET_STATE_FAILED = 3;

    /** Opaque id assigned by the framework, must be passed back unchanged. */
    long targetId;
    int uid;
    int pid;
    String processName;
    int state;
    long loadedVersionCode;
}
