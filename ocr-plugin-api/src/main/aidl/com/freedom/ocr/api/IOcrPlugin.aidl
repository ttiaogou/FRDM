package com.freedom.ocr.api;

import com.freedom.ocr.api.OcrOptions;
import com.freedom.ocr.api.OcrResult;
import android.os.ParcelFileDescriptor;

parcelable com.freedom.ocr.api.common.PluginInfo;

interface IOcrPlugin {
    com.freedom.ocr.api.common.PluginInfo getInfo();
    List<String> recognizeText(in ParcelFileDescriptor imageFd, in OcrOptions options);
    List<OcrResult> detect(in ParcelFileDescriptor imageFd, in OcrOptions options);
}
