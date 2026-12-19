package com.momentum.repo;

import com.momentum.model.Item;
import com.momentum.model.ItemStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ItemRepository extends JpaRepository<Item, Long> {

    List<Item> findByStreamId(Long streamId);

    List<Item> findByStreamIdAndStatusIn(Long streamId, Collection<ItemStatus> statuses);

    List<Item> findByStreamIdAndStatus(Long streamId, ItemStatus status);

    List<Item> findByStreamIdInAndStatus(Collection<Long> streamIds, ItemStatus status);

    List<Item> findTop3ByStreamIdOrderByCreatedAtDesc(Long streamId);

    boolean existsByStreamId(Long streamId);

    boolean existsByStreamIdAndStatusIn(Long streamId, Collection<ItemStatus> statuses);

    long countByStreamIdAndStatusIn(Long streamId, Collection<ItemStatus> statuses);

    long countByStreamIdAndStatus(Long streamId, ItemStatus status);

    @Query("select max(i.queuePosition) from Item i where i.streamId = :streamId and i.status = :status")
    Integer maxQueuePosition(@Param("streamId") Long streamId, @Param("status") ItemStatus status);
}
