package sync

import api.miniflux.HackernewsApiBuilder
import api.miniflux.HnEntryJson
import db.HnEntry
import hnentries.HnEntriesRepo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import org.koin.core.annotation.Single

@Single
class HnDownload(
    private val hnEntriesRepo: HnEntriesRepo,
) {

    val emptyMutableMap = mutableMapOf<Long, Int>()

    sealed class State {
        object Idle : State()
        data class Updated(val MfEntryId: String, val gotKids: Boolean) : State()
        data class StartSync(val current: Long, val total: Int, val parentTitle: String) : State()
        data class InitialSync(val current: Long, val total: Int) : State()
        data class FailedToSync(val cause: String) : State()
    }

    val state = MutableStateFlow<State>(State.Idle)

    private var current = 0L;

    private val api = HackernewsApiBuilder().build()

    suspend fun down(commentId: Long, mfEntryId: String){
        runCatching {
            current = 0;
            val parentEntry = parseEntry(api.getItem(commentId), mfEntryId)
            state.update { State.StartSync(current, (parentEntry.descendants ?: 0).toInt(), parentEntry.title ?: "") }
            if(!insertItemsIntoDB(parentEntry, mfEntryId,true))
            {
                state.update { State.FailedToSync("Failed to download comments.")}
            }else{
                state.update { State.Updated(mfEntryId, true) }
            }
        }.onFailure {
            state.update { State.FailedToSync("Failed to download comments.")}
        }
    }

    private fun parseEntry(hnEntryJson: HnEntryJson, mfEntryId: String): HnEntry{
        val text = if (hnEntryJson.deleted == null) hnEntryJson.text else "[deleted]"
        val by = if (hnEntryJson.by != null) hnEntryJson.by else "[unknown]"
        val kids: List<Long> = hnEntryJson.kids ?: emptyList()
        if (hnEntryJson.deleted == null && hnEntryJson.dead == null)
        {
            state.update { State.InitialSync(current++, kids.size) }
        }
        return HnEntry(
            by,
            hnEntryJson.id,
            hnEntryJson.parent,
            hnEntryJson.time,
            hnEntryJson.type,
            text,
            hnEntryJson.dead ?: false,
            kids.joinToString(),
            hnEntryJson.title,
            hnEntryJson.descendants,
            mfEntryId
        )
    }

    suspend fun insertItemsIntoDB(parentEntry: HnEntry, mfEntryId: String, getKids: Boolean) : Boolean{
        val kids: List<Long> = if(!parentEntry.kids.isNullOrEmpty()) parentEntry.kids.split(", ").map { it.toLong() } else emptyList()
        val dbEntries = mutableListOf(parentEntry)
        val kidsDb = downloadKids(kids, mfEntryId, getKids)
        if (kidsDb.isEmpty())
        {
            return false
        }
        dbEntries += kidsDb
        hnEntriesRepo.insertOrReplace(dbEntries)
        return true
    }

    suspend fun run(commentId: Long, mfEntryId: String, update: Boolean): SyncResult  {
        if (state.value != State.Idle) {
            if (update){
                current = 0;
                state.update { State.Idle }
            }else{
                return SyncResult.Failure(Exception("Already syncing"))
            }
        }
        runCatching {
            if (!hnEntriesRepo.entryExists(commentId)) {
                val parentEntry = parseEntry(api.getItem(commentId), mfEntryId)
                val kids: List<Long> = if(!parentEntry.kids.isNullOrEmpty()) parentEntry.kids.split(", ").map { it.toLong() } else emptyList()
                state.update { State.StartSync(current, kids.size, parentEntry.title ?: "") }
                if(!insertItemsIntoDB(parentEntry, mfEntryId, false))
                {
                    val msg = "Failed to get comments."
                    state.update { State.FailedToSync(msg) }
                    return SyncResult.Failure(Exception(msg))
                }else{
                    state.update { State.Updated(mfEntryId, false) }
                    return SyncResult.Success(0)
                }
            } else {
                val parentEntry = hnEntriesRepo.selectById(commentId).first()!!
                val kids: List<Long> = if(!parentEntry.kids.isNullOrEmpty()) parentEntry.kids.split(", ").map { it.toLong() } else emptyList()
                state.update { State.StartSync(current, kids.size, parentEntry.title ?: "") }
                if(!insertItemsIntoDB(parentEntry, mfEntryId, false))
                {
                    val msg = "Failed to get comments."
                    state.update { State.FailedToSync(msg) }
                    return SyncResult.Failure(Exception(msg))
                }else{
                    state.update { State.Updated(mfEntryId, false) }
                    return SyncResult.Success(0)
                }
            }
        }.onFailure {
            val msg = "Failed to get comments."
            state.update { State.FailedToSync(msg) }
            return SyncResult.Failure(Exception(msg))
        }

        state.update { State.Updated(mfEntryId, false) }
        return SyncResult.Success(0)
    }


    suspend private fun downloadKids(kids :List<Long>, mfEntryId: String, getKids : Boolean) : MutableList<HnEntry>  {
        val dbEntries = mutableListOf<HnEntry>()
        for (id in kids) {
            if (!hnEntriesRepo.entryExists(id) || getKids) {
                runCatching {
                    val parentEntry = parseEntry(api.getItem(id), mfEntryId)
                    dbEntries.add(parentEntry)
                    val kidsList: List<Long> = if(!parentEntry.kids.isNullOrEmpty()) parentEntry.kids.split(", ").map { it.toLong() } else emptyList()
                    if (getKids && kidsList.isNotEmpty()) {
                        val dbKids = downloadKids(kidsList, mfEntryId, true)
                        if (dbKids.isEmpty())
                        {
                            return mutableListOf<HnEntry>()
                        }
                        dbEntries += dbKids
                    }
                }.onFailure {
                    return mutableListOf<HnEntry>()
                }
            }else{
                dbEntries.add(hnEntriesRepo.selectById(id).first()!!)

                state.update { State.InitialSync(current++, kids.size) }
            }
        }
        return dbEntries
    }
}