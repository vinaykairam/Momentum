package com.momentum.service;

import com.momentum.model.Item;
import com.momentum.model.ItemStatus;
import com.momentum.repo.ItemRepository;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Queue order within a stream: by status, then manual position, then age. */
@Service
public class ItemQueue {

    public static final Set<ItemStatus> QUEUED = Set.of(ItemStatus.next, ItemStatus.active, ItemStatus.backlog);

    public static int statusRank(ItemStatus status) {
        return switch (status) {
            case next -> 0;
            case active -> 1;
            case backlog -> 2;
            case completed -> 3;
            case archived -> 4;
        };
    }

    private static final Comparator<Item> BY_POSITION = Comparator
            .comparingInt((Item i) -> i.queuePosition)
            .thenComparing(i -> i.createdAt, Comparator.nullsLast(Comparator.<OffsetDateTime>naturalOrder()))
            .thenComparing(i -> i.id, Comparator.nullsLast(Comparator.<Long>naturalOrder()));

    /** The order the Items page and Today use. */
    public static final Comparator<Item> ORDER = Comparator
            .comparingInt((Item i) -> statusRank(i.status))
            .thenComparing(BY_POSITION);

    private final ItemRepository items;

    public ItemQueue(ItemRepository items) {
        this.items = items;
    }

    public int nextPosition(Long streamId, ItemStatus status) {
        Integer max = items.maxQueuePosition(streamId, status);
        return max == null ? 0 : max + 1;
    }

    /** Swaps the item with its neighbour in the same stream and status. */
    public void reorder(Item item, String direction) {
        if (!QUEUED.contains(item.status)) return;
        List<Item> siblings = items.findByStreamIdAndStatus(item.streamId, item.status)
                .stream().sorted(BY_POSITION).toList();
        int index = -1;
        for (int i = 0; i < siblings.size(); i++) {
            if (siblings.get(i).id.equals(item.id)) index = i;
        }
        if (index < 0) return;
        Item neighbor;
        if ("up".equals(direction)) {
            if (index == 0) return;
            neighbor = siblings.get(index - 1);
        } else if ("down".equals(direction)) {
            if (index >= siblings.size() - 1) return;
            neighbor = siblings.get(index + 1);
        } else {
            return;
        }
        int position = item.queuePosition;
        item.queuePosition = neighbor.queuePosition;
        neighbor.queuePosition = position;
    }
}
