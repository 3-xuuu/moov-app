package com.moovpark.moovapp.content.internal;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Phần trong của {@code content.ListeningMedia}: nối sang thư viện media và URL ký. */
@Component
public class ListeningMediaStore {

    private final MediaService media;
    private final MediaUrls urls;

    ListeningMediaStore(MediaService media, MediaUrls urls) {
        this.media = media;
        this.urls = urls;
    }

    public void requireRoom(UUID centerId) {
        media.requireRoom(centerId);
    }

    public UUID save(UUID centerId, UUID staffId, byte[] bytes) {
        return media.storeListening(centerId, staffId, bytes);
    }

    public Optional<String> url(UUID centerId, UUID mediaId) {
        return Optional.ofNullable(urls.signed(centerId, List.of(mediaId)).get(mediaId));
    }
}
