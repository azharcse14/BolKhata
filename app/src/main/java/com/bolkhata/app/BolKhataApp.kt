package com.bolkhata.app

import android.app.Application
import com.bolkhata.core.models.ModelManager
import com.bolkhata.core.models.WorkModelManager
import com.bolkhata.feature.ledger.openLedger

class BolKhataApp : Application() {
    val ledger by lazy { openLedger(this) }
    val models: ModelManager by lazy { WorkModelManager(this) }
}
