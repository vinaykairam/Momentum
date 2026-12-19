package com.momentum.repo;

import com.momentum.model.Stream;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StreamRepository extends JpaRepository<Stream, Long> {

    List<Stream> findByActiveTrue();

    List<Stream> findByActiveTrueOrderByNameAsc();

    List<Stream> findAllByOrderByNameAsc();

    List<Stream> findByName(String name);

    Optional<Stream> findFirstByNameOrderByIdAsc(String name);

    Optional<Stream> findFirstByNameInOrderByIdAsc(Collection<String> names);

    Optional<Stream> findFirstByNameAndParentIdIsNull(String name);

    List<Stream> findByParentId(Long parentId);

    long countByParentId(Long parentId);
}
