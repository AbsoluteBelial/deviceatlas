package com.atlas.deviceinfo;

interface IShizukuTelemetryService {
    void destroy() = 16777114;
    String exec(String script) = 1;
    String readFastDynamic(boolean includeTopProcs) = 2;
    int getUid() = 3;
}
