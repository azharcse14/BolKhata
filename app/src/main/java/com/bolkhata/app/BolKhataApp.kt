package com.bolkhata.app

import android.app.Application
import com.bolkhata.feature.ledger.openLedger

class BolKhataApp : Application() {
    val ledger by lazy { openLedger(this) }
}
