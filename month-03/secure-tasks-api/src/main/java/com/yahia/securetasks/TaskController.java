package com.yahia.securetasks;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/tasks")
public class TaskController {

    private final TaskService taskService;

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    /** The Location header is relative (RFC 9110 allows it), so it never reflects the Host header. */
    @PostMapping
    public ResponseEntity<TaskResponse> create(JwtAuthenticationToken authentication,
            @Valid @RequestBody CreateTaskRequest request) {
        TaskResponse created = taskService.create(ownerId(authentication), request);
        return ResponseEntity.created(URI.create("/tasks/" + created.id())).body(created);
    }

    @GetMapping
    public List<TaskResponse> list(JwtAuthenticationToken authentication) {
        return taskService.list(ownerId(authentication));
    }

    @GetMapping("/{id}")
    public TaskResponse get(JwtAuthenticationToken authentication, @PathVariable long id) {
        return taskService.get(ownerId(authentication), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(JwtAuthenticationToken authentication, @PathVariable long id) {
        taskService.delete(ownerId(authentication), id);
    }

    /**
     * The authenticated user ID: the token's "sub" claim, which AccessTokenValidation has
     * already checked is a positive database ID in canonical form. This is the only source of
     * ownership; request bodies cannot carry an owner and path IDs only ever name a task.
     */
    private static long ownerId(JwtAuthenticationToken authentication) {
        return Long.parseLong(authentication.getName());
    }
}
