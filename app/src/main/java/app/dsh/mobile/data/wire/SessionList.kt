package app.dsh.mobile.data.wire

import kotlinx.serialization.Serializable

/** The few fields of a `session/list` row the picker shows; everything else is skipped while decoding. */
@Serializable
class SessionListValue(val items: List<SessionRow> = emptyList())

@Serializable
class SessionRow(
    val sessionId: String,
    val updatedAt: Long = 0,
    val running: Boolean = false,
    val blank: Boolean = false,
    val cwd: String = "",
    val parentSessionId: String? = null,
    val origin: String? = null,
    val projections: Projections? = null,
) {
    @Serializable
    class Projections(val values: Values? = null)

    @Serializable
    class Values(val title: String? = null)

    val title: String? get() = projections?.values?.title
}

@Serializable
class SessionPageValue(val records: List<kotlinx.serialization.json.JsonObject> = emptyList(), val hasMore: Boolean = false)

/** The answer of `fileUploads/upload`: an opaque receipt valid for one prompt in the same session. */
@Serializable
class UploadValue(val receiptId: String)

/** The answer of `session/attachment`: one stored image, base64-encoded. */
@Serializable
class ImageValue(val data: String)
