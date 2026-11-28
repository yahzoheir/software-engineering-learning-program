package com.yahia.securetasks;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Every read and delete is scoped to an owner in the SQL itself.
 *
 * <p>Deliberately extends {@link Repository} rather than JpaRepository: the unscoped
 * findById, findAll, deleteById and delete methods do not exist here, so no caller can
 * load or remove a task without naming its owner. saveAndFlush is exposed selectively.
 */
public interface TaskRepository extends Repository<Task, Long> {

    /** Flushes immediately so a foreign-key violation surfaces here, not at commit. */
    Task saveAndFlush(Task task);

    /** SELECT ... WHERE owner_id = ? ORDER BY id */
    List<Task> findByOwnerIdOrderByIdAsc(Long ownerId);

    /** SELECT ... WHERE id = ? AND owner_id = ?: another user's task is simply not found. */
    Optional<Task> findByIdAndOwnerId(Long id, Long ownerId);

    /**
     * One DELETE ... WHERE id = ? AND owner_id = ? statement: the ownership check and the
     * deletion are the same operation, so there is no window between checking and deleting.
     * Returns the number of rows deleted (0 or 1).
     */
    @Modifying
    @Query("DELETE FROM Task t WHERE t.id = :id AND t.ownerId = :ownerId")
    int deleteByIdAndOwnerId(@Param("id") Long id, @Param("ownerId") Long ownerId);
}
