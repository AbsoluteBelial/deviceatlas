package com.atlas.deviceinfo.model

import androidx.compose.runtime.Immutable

/**
 * v2.2.0 「发热诊断」数据契约（研发工程师产出数据，交互设计据此做界面）。
 * 只在界面可见时采样，后台不采；切回前台时历史会出现断档，用 [ThermalSample.gapBefore] 标记。
 */
@Immutable
data class ThermalSample(
    val timestampMs: Long,
    /** 整机放电功率（瓦），= |current_now| × voltage_now；充电时为负值，读不到为 null */
    val powerW: Float?,
    val skinC: Float?,
    val cpuC: Float?,
    val gpuC: Float?,
    val batteryC: Float?,
    val cpuLoadPct: Float?,
    /** 与上一个样本之间是否有断档（例如中途退到后台） */
    val gapBefore: Boolean = false
)

@Immutable
data class HotProcess(
    val pid: Int,
    val name: String,
    val cpuPct: Float,
    val rssMb: Int
)

enum class ThrottleState { NONE, LIGHT, HEAVY, UNKNOWN }

@Immutable
data class ThermalDiagState(
    /** 时间升序，最多保留 15 分钟 */
    val samples: List<ThermalSample> = emptyList(),
    val throttle: ThrottleState = ThrottleState.UNKNOWN,
    /** GPU 当前频率 / 最高频率（MHz），用于显示是否被降频 */
    val gpuCurMhz: Int = 0,
    val gpuMaxMhz: Int = 0,
    /** 按 CPU 占用排序的前 5 个进程；需 Root/Shizuku，标准模式为空 */
    val hotProcesses: List<HotProcess> = emptyList(),
    /** 当前权限模式下是否能读到功耗与进程（标准模式通常为 false，界面据此显示空态） */
    val privileged: Boolean = false
)
