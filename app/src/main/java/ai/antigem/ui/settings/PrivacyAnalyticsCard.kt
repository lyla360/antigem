package ai.antigem.ui.settings

import ai.antigem.data.analytics.AnalyticsConsent
import ai.antigem.data.analytics.AntigravityAnalytics
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun PrivacyAnalyticsCard(
    cardBg: androidx.compose.ui.graphics.Color,
    cardBorder: BorderStroke
) {
    val context = LocalContext.current
    val manager = remember { AntigravityAnalytics.get(context) } ?: return
    val state by manager.state.collectAsState()
    val consent = state.record.consent
    val pendingDelete = consent == AnalyticsConsent.DELETE_PENDING
    var confirmEnable by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            border = cardBorder
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "الخصوصية والإحصائيات",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (manager.localOnly) {
                                "وضع المعاينة المحلي (لا يرسل بيانات)"
                            } else {
                                "إشارة استخدام يومية مجهولة واحدة لخادمك الخاص"
                            },
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = consent == AnalyticsConsent.ENABLED,
                        enabled = !state.loading && !pendingDelete && !state.deleting,
                        onCheckedChange = { on ->
                            if (on) confirmEnable = true else manager.choose(false)
                        }
                    )
                }

                val lastText = state.record.lastDay?.let { epochDay ->
                    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                    fmt.format(Date(epochDay * 86_400_000L))
                } ?: "أبداً"
                Text(
                    text = "آخر إرسال (UTC): $lastText • لا تخزين للمحادثات أو المفاتيح أو عنوان IP.",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when {
                    state.saveFailed -> Text("تعذّر حفظ الإعداد محلياً.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                    state.deleting -> Text("جارٍ حذف السجل من الخادم…", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    state.missingIdentity -> Text("لا يوجد معرّف محفوظ لحذفه.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                    pendingDelete -> Text("بانتظار إعادة محاولة الحذف من الخادم.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.error)
                    consent == AnalyticsConsent.DELETED -> Text("تم حذف السجل وإيقاف المشاركة.", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.primary)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        enabled = !state.loading && !state.deleting,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(if (pendingDelete) "إعادة محاولة الحذف" else "حذف بياناتي")
                    }
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AntigravityAnalytics.PUBLIC_SUMMARY_URL)))
                            }.onFailure {
                                Toast.makeText(context, "تعذّر فتح الرابط", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Text("الإحصائيات العامة")
                    }
                }
            }
        }
    }

    if (confirmEnable) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { confirmEnable = false },
                title = { Text("تفعيل الإحصائيات الاختيارية") },
                text = {
                    Text(
                        "يرسل التطبيق مرة واحدة يومياً عند الفتح: معرّفاً مُشفّراً (SHA-256)، إصدار التطبيق، ونظام Android فقط. لا يتم جمع أي محادثات أو ملفات أو مفاتيح أو عنوان IP.",
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmEnable = false
                        manager.choose(true)
                    }) { Text("موافقة") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmEnable = false }) { Text("إلغاء") }
                }
            )
        }
    }

    if (confirmDelete) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("حذف سجل الجهاز") },
                text = {
                    Text(
                        "سيتم إيقاف المشاركة وإرسال طلب حذف للسجل المرتبط بهذا الجهاز من خادم الإحصائيات.",
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = false
                        manager.forget()
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDelete = false }) { Text("إلغاء") }
                }
            )
        }
    }
}
