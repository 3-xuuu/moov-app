package com.moovpark.moovapp.content;

import java.util.Optional;

/** Ảnh thẻ in của thư viện thế giới. */
public interface WorldPrintImages {
    Optional<byte[]> printImage(String worldSlug);
}
