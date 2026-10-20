package com.dulink.core.bluetooth

import java.io.InputStream

/** 每次 read 只产生接收块；调用方关闭 socket/流以解除阻塞。 */
fun readStreamBlocks(input: InputStream, active: () -> Boolean, receive: (ByteArray) -> Unit) {
    val buffer = ByteArray(4096)
    while (active()) {
        val count = input.read(buffer)
        check(count >= 0) { "对端结束字节流" }
        if (count > 0 && active()) receive(buffer.copyOf(count))
    }
}
