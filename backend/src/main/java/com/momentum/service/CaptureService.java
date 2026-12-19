package com.momentum.service;

import com.momentum.dto.Dtos.CaptureResponse;
import com.momentum.model.Item;
import com.momentum.model.ItemStatus;
import com.momentum.model.ItemType;
import com.momentum.model.Stream;
import com.momentum.repo.ItemRepository;
import com.momentum.repo.StreamRepository;
import com.momentum.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/** Quick capture: turns free text (often just a link) into an item in the chosen stream. */
@Service
public class CaptureService {

    private final StreamRepository streams;
    private final ItemRepository items;
    private final ItemQueue queue;
    private final UrlMetadata urls;

    public CaptureService(StreamRepository streams, ItemRepository items, ItemQueue queue, UrlMetadata urls) {
        this.streams = streams;
        this.items = items;
        this.queue = queue;
        this.urls = urls;
    }

    static ItemType detectType(String content, String url) {
        String target = url != null ? url : content;
        if (UrlMetadata.YOUTUBE.matcher(target).find()) return ItemType.youtube;
        if (UrlMetadata.URL.matcher(target).find()) return ItemType.link;
        if (content.length() > 200) return ItemType.note;
        if (content.strip().endsWith("?")) return ItemType.idea;
        return ItemType.task;
    }

    static String extractTitle(String content, ItemType type, String urlTitle) {
        if (urlTitle != null && !urlTitle.isEmpty()) return truncate(urlTitle, 500);
        String stripped = content.strip();
        String url = UrlMetadata.extractUrl(stripped);
        if (url != null && (type == ItemType.youtube || type == ItemType.link)) return truncate(url, 120);
        String firstLine = stripped.split("\n", -1)[0].strip();
        return firstLine.isEmpty() ? "Untitled capture" : truncate(firstLine, 500);
    }

    static String truncate(String text, int max) {
        return text.length() > max ? text.substring(0, max) : text;
    }

    @Transactional
    public CaptureResponse capture(String content, long streamId) {
        List<Stream> active = streams.findByActiveTrue();
        if (active.isEmpty()) throw ApiException.invalid("Add a stream before capturing items");
        Map<Long, Stream> byId = MomentumEngine.byId(active);
        Stream target = byId.get(streamId);
        if (target == null) throw ApiException.invalid("Selected stream not found");

        String url = UrlMetadata.extractUrl(content);
        String urlTitle = url != null ? urls.fetchTitle(url) : null;
        ItemType type = detectType(content, url);
        String title = extractTitle(content, type, urlTitle);

        Item item = new Item();
        item.streamId = target.id;
        item.title = title;
        item.description = type == ItemType.note ? content : null;
        item.url = url;
        item.itemType = type;
        item.queuePosition = queue.nextPosition(target.id, ItemStatus.backlog);
        items.save(item);

        return new CaptureResponse(item.id, title, type.name(), target.id, MomentumEngine.label(target, byId));
    }
}
