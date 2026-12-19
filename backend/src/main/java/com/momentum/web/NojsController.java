package com.momentum.web;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.momentum.model.Item;
import com.momentum.model.Stream;
import com.momentum.repo.StreamRepository;
import com.momentum.service.ItemService;
import com.momentum.service.MomentumEngine;
import com.momentum.service.StaticHome;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

/** Plain-HTML pages for browsers without (working) JavaScript, e.g. e-ink readers. */
@RestController
@RequestMapping("/nojs")
public class NojsController {

    private final MomentumEngine engine;
    private final ItemService items;
    private final StreamRepository streams;

    public NojsController(MomentumEngine engine, ItemService items, StreamRepository streams) {
        this.engine = engine;
        this.items = items;
        this.streams = streams;
    }

    private static ResponseEntity<String> html(String body) {
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_HTML, java.nio.charset.StandardCharsets.UTF_8)).body(body);
    }

    /** Inserted into index.html by nginx SSI; shown only when the React app can't run. */
    @GetMapping("/today")
    public ResponseEntity<String> today() {
        return html(StaticHome.todayFragment(engine.dailyFocus(5)));
    }

    @GetMapping("/items/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<String> item(@PathVariable long id) {
        Item item = items.get(id);
        Stream stream = streams.findById(item.streamId).orElse(null);
        Stream parent = stream != null && stream.parentId != null ? streams.findById(stream.parentId).orElse(null) : null;
        String label = stream == null ? "" : StaticHome.streamLabel(stream.name, parent != null ? parent.name : null);
        return html(StaticHome.itemPage(item, label));
    }

    /** Same completion path as Focus mode's Done (so Lab queues the next lesson). */
    @PostMapping("/items/{id}/done")
    public ResponseEntity<Void> done(@PathVariable long id) {
        items.update(id, new Body(JsonNodeFactory.instance.objectNode().put("status", "completed")));
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create("/")).build();
    }
}
