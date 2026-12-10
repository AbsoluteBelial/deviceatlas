package com.atlas.deviceinfo.data

/**
 * 固定容量 Float 环形缓冲，避免高频采样反复拷贝拼接列表。
 */
internal class FloatRingBuffer(private val capacity: Int) {
    private val buffer = FloatArray(capacity)
    private var head = 0
    private var count = 0

    fun add(value: Float) {
        if (capacity <= 0) return
        if (count < capacity) {
            buffer[(head + count) % capacity] = value
            count++
        } else {
            buffer[head] = value
            head = (head + 1) % capacity
        }
    }

    fun toList(): List<Float> {
        if (count == 0) return emptyList()
        return List(count) { i -> buffer[(head + i) % capacity] }
    }

    fun clear() {
        head = 0
        count = 0
    }
}
