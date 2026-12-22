package foo.pilz.freaklog.ui.utils

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.feature.ExperimentalPersonalHealthRecordApi
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"

/**
 * Built into Android 14+. On Android 12 and 13 it is the Health Connect app, which the SDK finds
 * through the `<queries>` entry in the manifest.
 */
fun isHealthConnectAvailable(context: Context): Boolean =
    HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

/** True on Android 12/13 when the Health Connect app is missing or too old. */
fun isHealthConnectInstallable(context: Context): Boolean =
    HealthConnectClient.getSdkStatus(context) ==
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED

@OptIn(ExperimentalPersonalHealthRecordApi::class)
fun isPersonalHealthRecordSupported(context: Context): Boolean =
    isHealthConnectAvailable(context) &&
        runCatching {
              HealthConnectClient.getOrCreate(context)
                  .features
                  .getFeatureStatus(HealthConnectFeatures.FEATURE_PERSONAL_HEALTH_RECORD) ==
                  HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            }
            .getOrDefault(false)

fun isReadHealthDataHistorySupported(context: Context): Boolean =
    isHealthConnectAvailable(context) &&
        runCatching {
              HealthConnectClient.getOrCreate(context)
                  .features
                  .getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
                  HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
            }
            .getOrDefault(false)

fun withOptionalHistoryPermission(context: Context, permissions: Set<String>): Set<String> {
  val base = permissions - HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
  return if (isReadHealthDataHistorySupported(context)) {
    base + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
  } else {
    base
  }
}

fun healthConnectInstallIntent(): Intent =
    Intent(
            Intent.ACTION_VIEW,
            "market://details?id=$HEALTH_CONNECT_PACKAGE&url=healthconnect%3A%2F%2Fonboarding"
                .toUri(),
        )
        .setPackage("com.android.vending")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

suspend fun hasHealthPermissions(context: Context, permissions: Set<String>): Boolean =
    HealthConnectClient.getOrCreate(context)
        .permissionController
        .getGrantedPermissions()
        .containsAll(permissions)

/**
 * Every record of [type] that starts in `[start - lookback, end]`, across all pages. Interval and
 * series records pass a 24 h lookback so entries that began before [start] are included; callers
 * trim to the exact range. Instantaneous records can pass [Duration.ZERO].
 */
suspend fun <T : Record> readHealthRecords(
    context: Context,
    type: KClass<T>,
    start: Instant,
    end: Instant,
    lookback: Duration = Duration.ofHours(24),
): List<T> =
    withContext(Dispatchers.IO) {
      val queryStart = if (lookback.isZero) start else start.minus(lookback)
      if (!queryStart.isBefore(end)) return@withContext emptyList()
      val queryEnd = if (lookback.isZero) end.plusMillis(1) else end
      val client = HealthConnectClient.getOrCreate(context)
      val records = mutableListOf<T>()
      var pageToken: String? = null
      do {
        val response =
            client.readRecords(
                ReadRecordsRequest(
                    recordType = type,
                    timeRangeFilter = TimeRangeFilter.between(queryStart, queryEnd),
                    pageSize = 5000,
                    pageToken = pageToken,
                )
            )
        records += response.records
        pageToken = response.pageToken
      } while (!pageToken.isNullOrEmpty())
      records
    }
