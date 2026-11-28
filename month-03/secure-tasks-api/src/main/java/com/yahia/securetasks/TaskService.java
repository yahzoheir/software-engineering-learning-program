package com.yahia.securetasks;

import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every method takes the owner ID as its first argument. Callers pass the authenticated user
 * ID from the validated access token; nothing in a request body or path can supply it. The
 * role is never consulted: USER and ADMIN are restricted to their own tasks alike.
 */
@Service
public class TaskService {

    static final String OWNER_FOREIGN_KEY = "fk_tasks_owner";
    private static final String FOREIGN_KEY_VIOLATION_SQL_STATE = "23503";

    private final TaskRepository taskRepository;

    public TaskService(TaskRepository taskRepository) {
        this.taskRepository = taskRepository;
    }

    /**
     * The foreign key is the guarantee against orphaned tasks: if the owner's account has been
     * deleted, PostgreSQL rejects the insert and nothing is stored. Checking for the account
     * first would still race with a concurrent deletion, so no such check is made.
     */
    @Transactional
    public TaskResponse create(long ownerId, CreateTaskRequest request) {
        try {
            return TaskResponse.from(taskRepository.saveAndFlush(new Task(ownerId, request.title())));
        } catch (DataIntegrityViolationException e) {
            if (violatesOwnerForeignKey(e)) {
                throw new AccountNoLongerExistsException(e);
            }
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public List<TaskResponse> list(long ownerId) {
        return taskRepository.findByOwnerIdOrderByIdAsc(ownerId).stream().map(TaskResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public TaskResponse get(long ownerId, long taskId) {
        return taskRepository.findByIdAndOwnerId(taskId, ownerId)
                .map(TaskResponse::from)
                .orElseThrow(TaskNotFoundException::new);
    }

    /** A single owner-scoped DELETE. Zero rows means missing or not owned: both are 404. */
    @Transactional
    public void delete(long ownerId, long taskId) {
        if (taskRepository.deleteByIdAndOwnerId(taskId, ownerId) == 0) {
            throw new TaskNotFoundException();
        }
    }

    static boolean violatesOwnerForeignKey(DataIntegrityViolationException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && FOREIGN_KEY_VIOLATION_SQL_STATE.equals(violation.getSQLState())
                    && OWNER_FOREIGN_KEY.equalsIgnoreCase(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
