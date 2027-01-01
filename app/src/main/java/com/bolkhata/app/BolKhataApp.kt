package com.bolkhata.app

import android.app.Application
import com.bolkhata.core.models.ModelManager
import com.bolkhata.core.models.WorkModelManager
import com.bolkhata.core.reply.LiteRtReplyEngine
import com.bolkhata.feature.ledger.openLedger

class BolKhataApp : Application() {
    val ledger by lazy { openLedger(this) }
    val models: ModelManager by lazy { WorkModelManager(this) }

    /** One per process: a loaded language model is too large to have twice. */
    val assistant by lazy { Assistant(models, LiteRtReplyEngine(this)) }
}
