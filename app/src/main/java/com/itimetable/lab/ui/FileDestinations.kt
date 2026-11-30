package com.itimetable.lab.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.result.contract.ActivityResultContracts

/** Suggest Downloads while allowing the system to keep all document providers available. */
internal class ImportDocument : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).downloads()
}

internal class ExportDocument : ActivityResultContracts.CreateDocument("application/octet-stream") {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input)
            .apply {
                type =
                    when (input.substringAfterLast('.').lowercase()) {
                        "ics" -> "text/calendar"
                        "csv" -> "text/csv"
                        "png" -> "image/png"
                        else -> "application/octet-stream"
                    }
            }
            .downloads()
}

private fun Intent.downloads() = apply {
    if (Build.VERSION.SDK_INT >= 26)
        putExtra(
            DocumentsContract.EXTRA_INITIAL_URI,
            DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Download",
            ),
        )
}
