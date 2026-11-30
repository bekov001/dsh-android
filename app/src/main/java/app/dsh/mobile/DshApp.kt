package app.dsh.mobile

import android.app.Application
import android.os.Build
import app.dsh.mobile.data.DshApi
import app.dsh.mobile.data.DshClient
import app.dsh.mobile.data.KeystoreVault

class DshApp : Application() {
    val api: DshApi by lazy { DshClient(KeystoreVault(this), deviceLabel = "DSH Android (${Build.MODEL})") }
}
