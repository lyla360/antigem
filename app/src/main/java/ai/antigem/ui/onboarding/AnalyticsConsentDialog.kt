package ai.antigem.ui.onboarding

import ai.antigem.data.analytics.AntigravityAnalytics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AnalyticsConsentDialog(manager: AntigravityAnalytics.Manager) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        AlertDialog(
            onDismissRequest = { manager.choose(false) },
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = "إحصائيات الاستخدام الاختيارية",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (manager.localOnly) {
                            "وضع المعاينة التجريبي (Debug): لن يُرسل أي طلب خارج الجهاز."
                        } else {
                            "هل تسمح بإرسال إشارة استخدام يومية مجهولة واحدة فقط إلى خادم Antigravity الخاص للمساعدة في متابعة الإصدارات النشطة؟"
                        },
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp
                    )
                    Text(
                        text = "• ما يُرسل: معرّف مُشفّر (SHA-256)، إصدار التطبيق، ونظام Android فقط.\n" +
                            "• ما لا يُرسل أبداً: لا محادثات، لا ملفات، لا مفاتيح، ولا عنوان IP.\n" +
                            "• عند اختيار «لا شكراً» لا يُرسل أي طلب على الإطلاق.",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = { manager.choose(true) }) {
                    Text("موافقة")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { manager.choose(false) }) {
                        Text("لا شكراً")
                    }
                }
            }
        )
    }
}
