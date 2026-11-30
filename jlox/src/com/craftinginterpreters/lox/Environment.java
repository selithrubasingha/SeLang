package com.craftinginterpreters.lox;

import java.util.HashMap;
import java.util.Map;

public class Environment {
    // Stores each variable's current value under its name.
    private final Map<String , Object> values = new HashMap<>();

    // Defines a variable or replaces its value in this environment.
    void define (String name , Object value ) {
        values.put(name , value );
    }

    // Updates an existing variable or reports an undefined name.
    void assign(Token name, Object value) {
        if (values.containsKey(name.lexeme)) {
            values.put(name.lexeme, value);
            return;
        }

        throw new RuntimeError(name, "Undefined variable '" + name.lexeme + "'.");
    }

    // Returns a variable's value or reports an undefined name.
    Object get(Token name) {
        if (values.containsKey(name.lexeme)) {
            return values.get(name.lexeme);
        }

        throw new RuntimeError( name , "Undefined variable '" + name.lexeme + "'.");
    }
}
