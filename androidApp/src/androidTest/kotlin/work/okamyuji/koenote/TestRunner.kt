package work.okamyuji.koenote

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner
import work.okamyuji.koenote.core.AuthResult

/** 自動テストでは指紋や顔を使えないので、認証だけを成功したことにする */
class TestApplication : KoenoteApplication() {
    override suspend fun authenticate() = AuthResult.Success
}

class TestRunner : AndroidJUnitRunner() {
    override fun newApplication(loader: ClassLoader, name: String, context: Context): Application =
        super.newApplication(loader, TestApplication::class.java.name, context)
}
