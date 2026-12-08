package com.freedom.ocr.api;

parcelable OcrResult {
    String text;
    float confidence;
    android.graphics.Rect bounds;
    android.os.Bundle extras;
}
