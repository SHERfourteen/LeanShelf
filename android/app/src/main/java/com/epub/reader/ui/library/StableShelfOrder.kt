// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

/** Metadata updates must not move an existing cover during an open/close cycle. */
class StableShelfOrder {
    private var ids=emptyList<String>()
    private var bySort="recent"
    private var revision=0
    fun reset() { ids=emptyList() }
    fun resolve(ranked:List<String>, sortKey:String, nextRevision:Int = 0):List<String> {
        if(ranked.isEmpty()) return emptyList()
        if(revision != nextRevision) {reset();revision=nextRevision}
        val current=ranked.toSet()
        val direct = sortKey != "recent"
        ids=if(ids.isEmpty() || direct || bySort!=sortKey) ranked.toList()
            else ids.filter {it in current} + ranked.filter {it !in ids}
        bySort=sortKey
        return ids
    }
}
