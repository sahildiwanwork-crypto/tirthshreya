package com.tirthshreya.marriage

data class PhotoItem(
    val previewUrl: String,
    val downloadUrl: String,
    val fileName: String,
    val albumName: String,
    val thumbUrl: String = toThumbUrl(previewUrl)
) {
    companion object {
        fun toThumbUrl(url: String): String {
            return if (url.contains("drive.google.com/thumbnail") && url.contains("sz=w1600")) {
                url.replace("sz=w1600", "sz=w400")
            } else {
                url
            }
        }
    }
}
