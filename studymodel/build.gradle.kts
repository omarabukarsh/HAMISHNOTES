// النموذج اللغوي للمراجعة: حزمة ملفات تصل مع التطبيق نفسه من Google Play (install-time)، لا عند أول استخدام.
plugins { id("com.android.asset-pack") }

assetPack {
    packName.set("studymodel")
    dynamicDelivery { deliveryType.set("install-time") }
}
