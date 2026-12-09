package org.opensleep.app.core.util

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opensleep.app.R
import org.opensleep.app.data.local.db.SessionType
import org.opensleep.app.data.local.db.entity.SleepSessionEntity
import org.opensleep.app.domain.engine.SleepInsightsEngine
import org.opensleep.app.domain.model.SleepHealthReport
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SleepReportExporter private constructor(
    private val context: Context?,
    private val insightsEngine: SleepInsightsEngine,
    @Suppress("UNUSED_PARAMETER") internalMarker: Int
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        insightsEngine: SleepInsightsEngine
    ) : this(context as Context?, insightsEngine, 0)

    companion object {
        internal fun createForTest(insightsEngine: SleepInsightsEngine): SleepReportExporter =
            SleepReportExporter(null, insightsEngine, 0)
    }

    internal fun buildCsvContent(
        report: SleepHealthReport,
        realSessions: List<SleepSessionEntity>,
        headerRow: String = "Date,Source,WakeMode,AsleepTime,WakeTime,TST_Min,TIB_Min,SOL_Min,WASO_Min,Efficiency_Pct,Rating",
        noDataToken: String = "No_Data",
        summaryLine: String = "\n# OpenSleep Report,${report.rangeLabel},Coverage ${report.validNightsCount}/${report.totalDays},Avg ${report.avgSleepMinutes} min,Non-diagnostic wellness heuristic\n"
    ): Pair<String, Int> {
        val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
        val byDay = realSessions
            .filter { it.sessionType == SessionType.NIGHT && !it.isIncomplete && !it.isDemo }
            .groupBy { it.referenceDateEpochDay }

        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append(headerRow).append('\n')

        var rowCount = 0
        for (day in report.startEpochDay..report.endEpochDay) {
            val dateStr = LocalDate.ofEpochDay(day).toString()
            val main = byDay[day]?.maxByOrNull { it.sleepDurationMs }
            if (main == null) {
                sb.append("$dateStr,$noDataToken,,,,,,,,,\n")
            } else {
                val metrics = insightsEngine.computeNightMetrics(main)
                val offset = ZoneOffset.ofTotalSeconds(main.zoneOffsetSeconds)
                val asleepStr = Instant.ofEpochMilli(main.asleepTimeMs)
                    .atOffset(offset)
                    .toLocalTime()
                    .format(timeFmt)
                val wakeStr = Instant.ofEpochMilli(main.wakeUpTimeMs)
                    .atOffset(offset)
                    .toLocalTime()
                    .format(timeFmt)
                sb.append(
                    listOf(
                        dateStr,
                        main.trackingMode.name,
                        main.wakeMode.name,
                        asleepStr,
                        wakeStr,
                        metrics.tstMinutes,
                        metrics.tibMinutes,
                        metrics.solMinutes ?: "",
                        metrics.wasoMinutes ?: "",
                        metrics.sleepEfficiencyPct ?: "",
                        main.sleepRating ?: ""
                    ).joinToString(",")
                ).append('\n')
                rowCount++
            }
        }
        sb.append(summaryLine)
        return sb.toString() to rowCount
    }

    suspend fun exportCsvToUri(
        targetUri: Uri,
        report: SleepHealthReport,
        realSessions: List<SleepSessionEntity>
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = requireNotNull(context) { "Android Context required for CSV export" }
            val header = ctx.getString(R.string.export_csv_header)
            val noData = ctx.getString(R.string.export_csv_no_data)
            val summary = "\n" + ctx.getString(
                R.string.export_csv_summary,
                report.rangeLabel,
                report.validNightsCount,
                report.totalDays,
                report.avgSleepMinutes
            ) + "\n"

            val (csvText, rowCount) = buildCsvContent(report, realSessions, header, noData, summary)
            ctx.contentResolver.openOutputStream(targetUri)?.use { os ->
                os.write(csvText.toByteArray(Charsets.UTF_8))
            } ?: error("Unable to open CSV output stream")
            rowCount
        }
    }

    internal fun buildNightRowLines(
        report: SleepHealthReport,
        realSessions: List<SleepSessionEntity>
    ): List<String> {
        return realSessions
            .filter {
                it.sessionType == SessionType.NIGHT &&
                    !it.isIncomplete &&
                    !it.isDemo &&
                    it.referenceDateEpochDay in report.startEpochDay..report.endEpochDay
            }
            .sortedByDescending { it.referenceDateEpochDay }
            .map { s ->
                val dStr = LocalDate.ofEpochDay(s.referenceDateEpochDay).toString()
                val m = insightsEngine.computeNightMetrics(s)
                "$dStr | ${s.trackingMode.name} | ${m.tstMinutes / 60}h${m.tstMinutes % 60}m | SE ${m.sleepEfficiencyPct ?: "--"}%"
            }
    }

    suspend fun exportPdfToUri(
        targetUri: Uri,
        report: SleepHealthReport,
        realSessions: List<SleepSessionEntity>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = requireNotNull(context) { "Android Context required for PDF export" }
            val document = PdfDocument()
            try {
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 18f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.DKGRAY
                    textSize = 13f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                }
                val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    textSize = 11f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                }
                val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.GRAY
                    textSize = 9.5f
                }

                val left = 40f
                val pageWidth = 595
                val pageHeight = 842
                val maxBodyY = 775f
                val footerText = ctx.getString(R.string.export_pdf_disclaimer)

                var pageNumber = 1
                var page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                var canvas = page.canvas
                var y = 48f

                fun finishCurrentPage() {
                    canvas.drawText(footerText, left, 805f, mutedPaint)
                    canvas.drawText("${ctx.getString(R.string.export_pdf_page)} $pageNumber", 515f, 805f, mutedPaint)
                    document.finishPage(page)
                }

                fun startNextPage() {
                    finishCurrentPage()
                    pageNumber++
                    page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                    canvas = page.canvas
                    y = 48f
                    canvas.drawText(ctx.getString(R.string.export_pdf_cont_header), left, y, headerPaint)
                    y += 22f
                }

                canvas.drawText(ctx.getString(R.string.export_pdf_title), left, y, titlePaint)
                y += 22f
                canvas.drawText(
                    ctx.getString(
                        R.string.export_pdf_range,
                        report.rangeLabel,
                        LocalDate.ofEpochDay(report.startEpochDay).toString(),
                        LocalDate.ofEpochDay(report.endEpochDay).toString()
                    ),
                    left, y, bodyPaint
                )
                y += 16f
                canvas.drawText(
                    ctx.getString(R.string.export_pdf_coverage, report.validNightsCount, report.totalDays, report.coveragePct),
                    left, y, bodyPaint
                )
                y += 26f

                canvas.drawText(ctx.getString(R.string.export_pdf_section_overview), left, y, headerPaint)
                y += 18f
                canvas.drawText(
                    ctx.getString(
                        R.string.export_pdf_avg_med,
                        report.avgSleepMinutes / 60,
                        report.avgSleepMinutes % 60,
                        report.medianSleepMinutes / 60,
                        report.medianSleepMinutes % 60
                    ),
                    left, y, bodyPaint
                )
                y += 16f
                canvas.drawText(
                    ctx.getString(
                        R.string.export_pdf_eff_sol_waso,
                        report.avgEfficiencyPct?.let { "$it%" } ?: "--",
                        report.avgSolMinutes?.let { "${it}m" } ?: "--",
                        report.avgWasoMinutes?.let { "${it}m" } ?: "--"
                    ),
                    left, y, bodyPaint
                )
                y += 16f
                canvas.drawText(ctx.getString(R.string.export_pdf_sources, report.dominantSourceLabel), left, y, bodyPaint)
                y += 26f

                canvas.drawText(ctx.getString(R.string.export_pdf_section_regularity), left, y, headerPaint)
                y += 18f
                val reg = report.regularity
                canvas.drawText(
                    ctx.getString(R.string.export_pdf_bedtime_var, reg.typicalBedtimeLabel, reg.bedtimeVariabilityMin),
                    left, y, bodyPaint
                )
                y += 16f
                canvas.drawText(
                    ctx.getString(R.string.export_pdf_wake_mid, reg.typicalWakeLabel, reg.wakeVariabilityMin, reg.sleepMidpointLabel),
                    left, y, bodyPaint
                )
                y += 16f
                reg.socialJetlagMinutes?.let { shift ->
                    canvas.drawText(ctx.getString(R.string.export_pdf_social_jetlag, shift), left, y, bodyPaint)
                    y += 16f
                }
                y += 12f

                canvas.drawText(ctx.getString(R.string.export_pdf_section_nights), left, y, headerPaint)
                y += 18f
                val nightRows = buildNightRowLines(report, realSessions)
                nightRows.forEach { line ->
                    if (y > maxBodyY) {
                        startNextPage()
                    }
                    canvas.drawText(line, left, y, bodyPaint)
                    y += 15f
                }

                finishCurrentPage()
                ctx.contentResolver.openOutputStream(targetUri)?.use { os ->
                    document.writeTo(os)
                } ?: error("Unable to open PDF output stream")
            } finally {
                document.close()
            }
        }
    }
}
