package com.example.teleprompter_xw

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.teleprompter_xw.ui.ScriptViewModel
import com.example.teleprompter_xw.ui.theme.Teleprompter_xwTheme

/**
 * 微信等外部 App「分享/发送到」的接收页（ACTION_SEND text/plain）。
 * 半透明遮罩 + 底部弹层：预览标题与正文，提供「直接导入」「导入并编辑」「取消」。
 * 内容去空白比对去重：完全相同不重复建，提示已在库里。
 */
class ShareActivity : ComponentActivity() {

    private val viewModel: ScriptViewModel by viewModels()

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty().trim()
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
        if (text.isBlank()) {
            Toast.makeText(this, getString(R.string.share_import_empty_toast), Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val title = viewModel.previewImportTitle(subject, text)
        val preview = text.lines().take(8).joinToString("\n")

        setContent {
            Teleprompter_xwTheme {
                ShareImportSheet(
                    title = title,
                    contentPreview = preview,
                    onImport = {
                        viewModel.importSharedText(text, subject) { _, existed ->
                            runOnUiThread {
                                Toast.makeText(
                                    this,
                                    if (existed) getString(R.string.share_import_duplicate_toast)
                                    else getString(R.string.share_imported_toast, title),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            finish()
                        }
                    },
                    onImportAndEdit = {
                        viewModel.importSharedText(text, subject) { id, _ ->
                            // 导入（或复用已有条目）后进编辑页继续调整
                            startActivity(
                                Intent(this, MainActivity::class.java)
                                    .putExtra(MainActivity.EXTRA_OPEN_SCRIPT, id)
                            )
                            finish()
                        }
                    },
                    onCancel = { finish() }
                )
            }
        }
    }
}

@Composable
internal fun ShareImportSheet(
    title: String,
    contentPreview: String,
    onImport: () -> Unit,
    onImportAndEdit: () -> Unit,
    onCancel: () -> Unit,
    sheetTitleRes: Int = R.string.share_import_title
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .clickable { onCancel() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = false) {},
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            )
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(sheetTitleRes),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = contentPreview,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = onImport,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text(stringResource(R.string.share_import_confirm))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onImportAndEdit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text(stringResource(R.string.share_import_edit))
                }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.share_import_cancel))
                }
            }
        }
    }
}
