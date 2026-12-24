package com.amani.amani_files

import android.os.Environment
import android.os.StatFs
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "amani/storage")
            .setMethodCallHandler { call, result ->
                if (call.method == "usage") {
                    val stat = StatFs(Environment.getExternalStorageDirectory().path)
                    result.success(mapOf(
                        "total" to stat.totalBytes,
                        "free" to stat.availableBytes
                    ))
                } else result.notImplemented()
            }
    }
}
