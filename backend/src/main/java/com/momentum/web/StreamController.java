package com.momentum.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.momentum.dto.Dtos.StreamResponse;
import com.momentum.model.Stream;
import com.momentum.model.StreamCategory;
import com.momentum.model.StreamType;
import com.momentum.repo.StreamRepository;
import com.momentum.service.MomentumEngine;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/streams")
public class StreamController {

    private final StreamRepository streams;
    private final MomentumEngine engine;

    public StreamController(StreamRepository streams, MomentumEngine engine) {
        this.streams = streams;
        this.engine = engine;
    }

    private Stream get(long id) {
        return streams.findById(id).orElseThrow(() -> ApiException.notFound("Stream not found"));
    }

    private Stream parentFor(long parentId) {
        Stream parent = streams.findById(parentId).orElseThrow(() -> ApiException.notFound("Parent stream not found"));
        if (parent.parentId != null) throw ApiException.badRequest("Sub-streams can only be added to main streams");
        return parent;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<StreamResponse> list() {
        return streams.findAllByOrderByNameAsc().stream().map(StreamResponse::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public StreamResponse create(@RequestBody JsonNode json) {
        Body body = new Body(json);
        String name = body.str("name", 1, 255);
        if (name == null) throw ApiException.invalid("name: field required");
        Stream stream = new Stream();
        stream.name = name;
        stream.description = body.str("description");
        StreamCategory category = body.enumValue("category", StreamCategory.class);
        stream.category = category != null ? category : StreamCategory.everyday;
        StreamType type = body.enumValue("type", StreamType.class);
        stream.type = type != null ? type : StreamType.short_term;
        Double weight = body.number("priority_weight", 0.1, 10.0);
        stream.priorityWeight = weight != null ? weight : 1.0;
        Boolean active = body.bool("active");
        stream.active = active == null || active;
        Long parentId = body.id("parent_id");
        if (parentId != null) {
            Stream parent = parentFor(parentId);
            stream.parentId = parent.id;
            stream.category = parent.category;
            stream.type = parent.type;
        }
        streams.saveAndFlush(stream);
        engine.refreshAll();
        return StreamResponse.of(stream);
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public StreamResponse one(@PathVariable long id) {
        return StreamResponse.of(get(id));
    }

    @PatchMapping("/{id}")
    @Transactional
    public StreamResponse update(@PathVariable long id, @RequestBody JsonNode json) {
        Body body = new Body(json);
        Stream stream = get(id);
        boolean isChild = stream.parentId != null;

        // A sub-stream keeps its parent's category, and can't be moved.
        boolean parentSent = !isChild && body.has("parent_id");
        Long newParentId = parentSent ? body.id("parent_id") : null;
        if (newParentId != null) {
            if (streams.countByParentId(stream.id) > 0) {
                throw ApiException.badRequest("Cannot reparent a stream that has sub-streams");
            }
            parentFor(newParentId);
        }

        if (body.has("name")) {
            String name = body.str("name", 1, 255);
            if (name == null) throw ApiException.invalid("name: must not be null");
            stream.name = name;
        }
        if (body.has("description")) stream.description = body.str("description");
        boolean categoryChanged = false;
        if (!isChild && body.has("category")) {
            StreamCategory category = body.enumValue("category", StreamCategory.class);
            if (category == null) throw ApiException.invalid("category: must not be null");
            stream.category = category;
            categoryChanged = true;
        }
        if (body.has("type")) {
            StreamType type = body.enumValue("type", StreamType.class);
            if (type == null) throw ApiException.invalid("type: must not be null");
            stream.type = type;
        }
        if (body.has("priority_weight")) {
            Double weight = body.number("priority_weight", 0.1, 10.0);
            if (weight == null) throw ApiException.invalid("priority_weight: must not be null");
            stream.priorityWeight = weight;
        }
        if (body.has("active")) {
            Boolean active = body.bool("active");
            if (active == null) throw ApiException.invalid("active: must not be null");
            stream.active = active;
        }
        if (parentSent) stream.parentId = newParentId;

        if (categoryChanged) {
            for (Stream child : streams.findByParentId(stream.id)) child.category = stream.category;
        }
        engine.refreshAll();
        return StreamResponse.of(stream);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    public void delete(@PathVariable long id) {
        // Sub-streams and items go with it (ON DELETE CASCADE).
        streams.delete(get(id));
    }
}
