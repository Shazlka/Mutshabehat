package com.shazlka.qiraat.reader

/**
 * The text a reader shares when a Qiraat entry looks wrong (iOS `QiraatErrorReport`). It carries only facts the
 * app already holds; nothing is sent over the network.
 */
internal data class QiraatErrorReport(
    val page: Int,
    val ayah: String,
    val token: Int,
    val word: String,
    val variantIDs: List<String>,
    val rulingIDs: List<String>,
) {
    constructor(item: WordSelection) : this(
        page = item.word.page,
        ayah = item.word.ayahKey.toString(),
        token = item.word.indexInAyah,
        word = item.word.textUthmani,
        variantIDs = item.selection.variants.map { it.id },
        rulingIDs = item.selection.rulings.map { it.id },
    )

    val text: String
        get() = buildList {
            add("بلاغ عن خطأ في القراءات")
            add("الصفحة: $page")
            add("الموضع: $ayah:$token")
            add("الكلمة: $word")
            if (variantIDs.isNotEmpty()) add("الوجوه: " + variantIDs.joinToString("، "))
            if (rulingIDs.isNotEmpty()) add("الأحكام: " + rulingIDs.joinToString("، "))
        }.joinToString("\n")
}
