package com.tom_roush.pdfbox.cos

open class COSBase

class COSName private constructor(val name: String) : COSBase() {
    override fun toString() = "/$name"
    companion object {
        fun getPDFName(n: String) = COSName(n)
        val RESOURCES = COSName("Resources")
        val CONTENTS = COSName("Contents")
        val NAMES = COSName("Names")
    }
}

/** قاموس مبسّط: صفحات الآيباد تحمل مواردها كاملة دائمًا. */
open class COSDictionary : COSBase() {
    fun containsKey(name: COSName): Boolean = true
    fun getDictionaryObject(name: COSName): COSBase? = null
}

class COSArray : COSBase() {
    fun size() = 0
}

class COSStream : COSDictionary()
