package com.doctorops.controller;

import com.doctorops.model.ConnectionRequest;
import com.doctorops.model.ConnectionResponse;
import com.doctorops.model.OpsConnection;
import com.doctorops.model.QueryRequest;
import com.doctorops.service.ConnectorService;
import com.doctorops.store.ConnectionStore;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/connections")
public class ConnectionController {

    private final ConnectionStore store;
    private final ConnectorService connectors;

    public ConnectionController(ConnectionStore store, ConnectorService connectors) {
        this.store = store;
        this.connectors = connectors;
    }

    @GetMapping
    public List<ConnectionResponse> list(
            @RequestParam(required = false) String project) {
        return store.list().stream()
                .filter(c -> project == null || project.isBlank()
                        || project.equalsIgnoreCase(c.getProject()))
                .map(ConnectionResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public ConnectionResponse get(@PathVariable String id) {
        return ConnectionResponse.from(store.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConnectionResponse create(@RequestBody ConnectionRequest request) {
        request.validateForCreate();
        OpsConnection created = store.create(request.toConnection(null));
        return ConnectionResponse.from(created);
    }

    @PutMapping("/{id}")
    public ConnectionResponse update(@PathVariable String id,
                                     @RequestBody ConnectionRequest request) {
        OpsConnection existing = store.get(id);
        // Blank password in the payload keeps the stored one.
        OpsConnection merged = request.toConnection(existing);
        if (merged.getName() == null || merged.getName().isBlank()
                || merged.getType() == null) {
            throw new IllegalArgumentException("name and type are required");
        }
        return ConnectionResponse.from(store.update(id, merged));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        store.delete(id);
    }

    /**
     * Test an unsaved connection payload, or a saved one by sending its id
     * (stored password is reused when the payload password is blank).
     */
    @PostMapping("/test")
    public Map<String, Object> test(@RequestBody ConnectionRequest request) {
        OpsConnection connection;
        if (request.getId() != null && store.exists(request.getId())) {
            connection = request.toConnection(store.get(request.getId()));
        } else {
            if (request.getType() == null) {
                throw new IllegalArgumentException("type is required to test a connection");
            }
            connection = request.toConnection(null);
            if (connection.getName() == null) {
                connection.setName("unsaved");
            }
        }
        return connectors.test(connection);
    }

    /**
     * Run SQL against a POSTGRES connection. Write statements are rejected
     * by the read-only guard unless the connection is not read-only AND
     * confirmWrite=true (PROD always requires confirmation).
     */
    @PostMapping("/{id}/query")
    public Map<String, Object> query(@PathVariable String id,
                                     @RequestBody QueryRequest request) {
        OpsConnection connection = store.get(id);
        return connectors.query(connection, request.getSql(), request.isConfirmWrite());
    }
}
