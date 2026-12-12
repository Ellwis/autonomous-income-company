package com.aic.core.agents.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Iterator;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AgentSchemaValidator {
    private final ObjectMapper mapper;

    public AgentSchemaValidator(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public void validate(Map<String, Object> schema, Map<String, Object> payload) {
        JsonNode schemaNode = mapper.valueToTree(schema);
        JsonNode payloadNode = mapper.valueToTree(payload);
        JsonNode required = schemaNode.path("required");
        if (required.isArray()) {
            for (JsonNode field : required) {
                String name = field.asText();
                if (!payloadNode.hasNonNull(name)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing required agent input: " + name);
                }
            }
        }

        JsonNode properties = schemaNode.path("properties");
        if (!properties.isObject()) return;
        Iterator<Map.Entry<String, JsonNode>> fields = properties.fields();
        while (fields.hasNext()) {
            var field = fields.next();
            JsonNode value = payloadNode.get(field.getKey());
            if (value == null || value.isNull()) continue;
            JsonNode definition = field.getValue();
            String type = definition.path("type").asText("");
            boolean valid = switch (type) {
                case "string" -> value.isTextual();
                case "object" -> value.isObject();
                case "array" -> value.isArray();
                case "number" -> value.isNumber();
                case "integer" -> value.isIntegralNumber();
                case "boolean" -> value.isBoolean();
                default -> true;
            };
            if (!valid) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Agent input '" + field.getKey() + "' must be of type " + type);
            }
            if (value.isTextual()) {
                int length = value.asText().length();
                if (definition.has("minLength") && length < definition.path("minLength").asInt())
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Agent input '" + field.getKey() + "' is too short");
                if (definition.has("maxLength") && length > definition.path("maxLength").asInt())
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Agent input '" + field.getKey() + "' is too long");
            }
        }
    }
}
