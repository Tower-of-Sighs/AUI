package com.sighs.apricitytext.api;

/** Actual content size including overflow. Min-content uses the non-hanging width of each line. */
public record Measurement(double width, double height, int lineCount) {}
