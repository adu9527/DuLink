package com.dulink.app

import android.app.Application
import com.dulink.core.data.ConnectionRepository

/** 集中式依赖装配；正式接入平台连接时继续共享同一仓库。 */
class DuLinkApplication : Application() {
    val connectionRepository by lazy { ConnectionRepository() }
}
