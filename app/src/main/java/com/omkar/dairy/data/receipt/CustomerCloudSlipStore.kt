package com.omkar.dairy.data.receipt

import android.content.Context
import com.omkar.dairy.domain.model.CloudSlipSyncStatus
import com.omkar.dairy.domain.model.CloudSlipType
import com.omkar.dairy.domain.model.CustomerCloudSlipMetadata
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Durable atomic local index for customer-account cloud PDF slips.
 * Keeps Room schema untouched while guaranteeing offline durability, tenant/customer isolation,
 * reactive UI updates, and SHA-256 deduplication across restarts and logout.
 */
class CustomerCloudSlipStore(private val context: Context) {

    private val lock = Any()
    private val storeFile = File(context.filesDir, "customer_cloud_slips_v1.json")
    private val slipsState = MutableStateFlow(readAllFromDisk())

    fun observeForCustomer(dairyId: Long, customerId: Long): Flow<List<CustomerCloudSlipMetadata>> {
        return slipsState.map { list ->
            list.filter { it.dairyId == dairyId && it.customerId == customerId }
                .sortedByDescending { it.updatedAtMillis }
        }
    }

    fun observeForDairy(dairyId: Long): Flow<List<CustomerCloudSlipMetadata>> {
        return slipsState.map { list ->
            list.filter { it.dairyId == dairyId }
                .sortedByDescending { it.updatedAtMillis }
        }
    }

    fun getAll(): List<CustomerCloudSlipMetadata> = slipsState.value

    fun getBySlipId(slipId: String): CustomerCloudSlipMetadata? {
        return slipsState.value.firstOrNull { it.slipId == slipId }
    }

    fun getByReceiptId(receiptId: Long): CustomerCloudSlipMetadata? {
        return slipsState.value.firstOrNull { it.receiptId == receiptId }
    }

    fun upsert(item: CustomerCloudSlipMetadata): CustomerCloudSlipMetadata {
        synchronized(lock) {
            val current = readAllFromDisk().toMutableList()
            val idx = current.indexOfFirst { it.slipId == item.slipId }
            if (idx >= 0) {
                current[idx] = item
            } else {
                current.add(item)
            }
            val sorted = current.sortedByDescending { it.updatedAtMillis }
            writeAllToDisk(sorted)
            slipsState.value = sorted
            return item
        }
    }

    fun clearAllForTesting() {
        synchronized(lock) {
            if (storeFile.exists()) storeFile.delete()
            slipsState.value = emptyList()
        }
    }

    private fun readAllFromDisk(): List<CustomerCloudSlipMetadata> {
        synchronized(lock) {
            if (!storeFile.exists() || storeFile.length() == 0L) return emptyList()
            return runCatching {
                val raw = storeFile.readText(Charsets.UTF_8)
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        add(fromJson(obj))
                    }
                }
            }.getOrDefault(emptyList())
        }
    }

    private fun writeAllToDisk(items: List<CustomerCloudSlipMetadata>) {
        val arr = JSONArray()
        items.forEach { arr.put(toJson(it)) }
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(storeFile)) {
            storeFile.writeText(arr.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun toJson(item: CustomerCloudSlipMetadata): JSONObject {
        return JSONObject().apply {
            put("slipId", item.slipId)
            put("dairyId", item.dairyId)
            put("dairyCode", item.dairyCode)
            put("ownerId", item.ownerId)
            put("ownerUid", item.ownerUid)
            put("customerId", item.customerId)
            put("customerCode", item.customerCode)
            put("customerName", item.customerName)
            put("customerUid", item.customerUid ?: JSONObject.NULL)
            put("receiptId", item.receiptId ?: JSONObject.NULL)
            put("receiptNumber", item.receiptNumber)
            put("slipType", item.slipType.name)
            put("milkTypeCode", item.milkTypeCode)
            put("sessionCode", item.sessionCode)
            put("collectionDate", item.collectionDate ?: JSONObject.NULL)
            put("periodStartDate", item.periodStartDate ?: JSONObject.NULL)
            put("periodEndDate", item.periodEndDate ?: JSONObject.NULL)
            put("localFilePath", item.localFilePath ?: JSONObject.NULL)
            put("storagePath", item.storagePath)
            put("fileName", item.fileName)
            put("checksumSha256", item.checksumSha256)
            put("fileSizeBytes", item.fileSizeBytes)
            put("recordVersion", item.recordVersion)
            put("syncStatus", item.syncStatus.name)
            put("lastError", item.lastError ?: JSONObject.NULL)
            put("createdAtMillis", item.createdAtMillis)
            put("updatedAtMillis", item.updatedAtMillis)
        }
    }

    private fun fromJson(obj: JSONObject): CustomerCloudSlipMetadata {
        fun optNullableString(key: String): String? {
            if (obj.isNull(key)) return null
            val v = obj.optString(key, "")
            return v.takeIf { it.isNotBlank() }
        }
        val receiptIdVal = if (obj.isNull("receiptId")) null else obj.optLong("receiptId", 0L).takeIf { it > 0L }
        return CustomerCloudSlipMetadata(
            slipId = obj.getString("slipId"),
            dairyId = obj.optLong("dairyId", 1L),
            dairyCode = obj.optString("dairyCode", "DRY_00001"),
            ownerId = obj.optLong("ownerId", 1L),
            ownerUid = obj.optString("ownerUid", ""),
            customerId = obj.optLong("customerId", 0L),
            customerCode = obj.optString("customerCode", ""),
            customerName = obj.optString("customerName", ""),
            customerUid = optNullableString("customerUid"),
            receiptId = receiptIdVal,
            receiptNumber = obj.optString("receiptNumber", ""),
            slipType = CloudSlipType.fromCode(obj.optString("slipType")),
            milkTypeCode = obj.optString("milkTypeCode", "BOTH"),
            sessionCode = obj.optString("sessionCode", "ALL"),
            collectionDate = optNullableString("collectionDate"),
            periodStartDate = optNullableString("periodStartDate"),
            periodEndDate = optNullableString("periodEndDate"),
            localFilePath = optNullableString("localFilePath"),
            storagePath = obj.optString("storagePath", ""),
            fileName = obj.optString("fileName", ""),
            checksumSha256 = obj.optString("checksumSha256", ""),
            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
            recordVersion = obj.optInt("recordVersion", 1),
            syncStatus = CloudSlipSyncStatus.fromCode(obj.optString("syncStatus")),
            lastError = optNullableString("lastError"),
            createdAtMillis = obj.optLong("createdAtMillis", 0L),
            updatedAtMillis = obj.optLong("updatedAtMillis", 0L)
        )
    }

    companion object {
        fun computeSha256(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
