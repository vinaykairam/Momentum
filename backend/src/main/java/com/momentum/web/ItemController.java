package com.momentum.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.momentum.dto.Dtos.ItemResponse;
import com.momentum.dto.Dtos.LabNeighbors;
import com.momentum.model.Item;
import com.momentum.model.Stream;
import com.momentum.repo.ItemRepository;
import com.momentum.repo.StreamRepository;
import com.momentum.service.GeniusLab;
import com.momentum.service.ItemQueue;
import com.momentum.service.ItemService;
import com.momentum.service.MomentumEngine;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/items")
public class ItemController {

    private static final List<String> CSV_COLUMNS = List.of("id", "title", "stream", "status", "item_type", "importance",
            "effort_estimate", "estimated_duration", "queue_position", "url", "description", "notes", "created_at",
            "updated_at", "last_accessed");

    private final ItemService service;
    private final ItemRepository items;
    private final StreamRepository streams;
    private final GeniusLab lab;

    public ItemController(ItemService service, ItemRepository items, StreamRepository streams, GeniusLab lab) {
        this.service = service;
        this.items = items;
        this.streams = streams;
        this.lab = lab;
    }

    @GetMapping
    public List<ItemResponse> list(@RequestParam(name = "stream_id", required = false) Long streamId) {
        return service.list(streamId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ItemResponse create(@RequestBody JsonNode body) {
        return service.create(new Body(body));
    }

    @GetMapping("/export.csv")
    @Transactional(readOnly = true)
    public ResponseEntity<String> exportCsv() {
        Map<Long, Stream> byId = MomentumEngine.byId(streams.findAll());
        List<Item> all = items.findAll().stream()
                .sorted(Comparator.comparing((Item i) -> i.streamId).thenComparing(ItemQueue.ORDER))
                .toList();
        StringBuilder csv = new StringBuilder("\ufeff"); // BOM so Excel opens UTF-8 correctly
        csv.append(String.join(",", CSV_COLUMNS)).append("\r\n");
        for (Item item : all) {
            List<String> row = new ArrayList<>();
            for (String column : CSV_COLUMNS) row.add(csvCell(column.equals("stream") ? streamPath(item.streamId, byId) : value(item, column)));
            csv.append(String.join(",", row)).append("\r\n");
        }
        String filename = "momentum-items-" + LocalDate.now(ZoneOffset.UTC) + ".csv";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv; charset=utf-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(csv.toString());
    }

    private static String streamPath(Long streamId, Map<Long, Stream> byId) {
        List<String> names = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        Stream current = byId.get(streamId);
        while (current != null && seen.add(current.id)) {
            names.add(0, current.name);
            current = current.parentId != null ? byId.get(current.parentId) : null;
        }
        return String.join(" / ", names);
    }

    private static Object value(Item item, String column) {
        return switch (column) {
            case "id" -> item.id;
            case "title" -> item.title;
            case "status" -> item.status;
            case "item_type" -> item.itemType;
            case "importance" -> item.importance;
            case "effort_estimate" -> item.effortEstimate;
            case "estimated_duration" -> item.estimatedDuration;
            case "queue_position" -> item.queuePosition;
            case "url" -> item.url;
            case "description" -> item.description;
            case "notes" -> item.notes;
            case "created_at" -> item.createdAt;
            case "updated_at" -> item.updatedAt;
            case "last_accessed" -> item.lastAccessed;
            default -> null;
        };
    }

    /** Quotes a cell only when needed, like Python's csv module. */
    static String csvCell(Object value) {
        if (value == null) return "";
        String text = value instanceof Enum<?> e ? e.name()
                : value instanceof java.time.OffsetDateTime t ? t.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                : value.toString();
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    @GetMapping("/{id}")
    public ItemResponse one(@PathVariable long id) {
        return service.open(id);
    }

    @GetMapping("/{id}/lab-neighbors")
    public LabNeighbors labNeighbors(@PathVariable long id) {
        return lab.neighbors(service.get(id));
    }

    @PatchMapping("/{id}")
    public ItemResponse update(@PathVariable long id, @RequestBody JsonNode body) {
        return service.update(id, new Body(body));
    }

    @PostMapping("/{id}/first-step")
    public ItemResponse firstStep(@PathVariable long id) {
        return service.firstStep(id);
    }

    @PostMapping("/{id}/progress")
    public ItemResponse progress(@PathVariable long id, @RequestBody(required = false) JsonNode body) {
        return service.progress(id, new Body(body));
    }

    @PostMapping("/{id}/snooze")
    public ItemResponse snooze(@PathVariable long id, @RequestBody(required = false) JsonNode body) {
        return service.snooze(id, new Body(body));
    }

    @PostMapping("/{id}/split")
    public List<ItemResponse> split(@PathVariable long id) {
        return service.split(id);
    }

    @PostMapping("/{id}/reorder")
    public ItemResponse reorder(@PathVariable long id, @RequestBody JsonNode body) {
        return service.reorder(id, new Body(body));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        service.delete(id);
    }
}
