package api.miniflux

data class HnEntryJson(
    val by: String? = null,
    val id: Long = 0,
    val parent: Long = 0,
    val text: String? = "",
    val time: Long = 0,
    val type: String = "",
    val dead: Boolean? = null,
    val deleted: Boolean? = false,
    val kids: List<Long>?,
    val descendants: Long? = 0,
    val title: String? = ""
)
