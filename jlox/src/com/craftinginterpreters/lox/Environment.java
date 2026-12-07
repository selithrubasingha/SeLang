package com.craftinginterpreters.lox;

import java.util.HashMap;
import java.util.Map;

public class Environment {


    final Environment enclosing;
    // Stores each variable's current value under its name.
    private final Map<String , Object> values = new HashMap<>();

     Environment() {
        enclosing = null;
    }

    Environment(Environment enclosing) {
        this.enclosing = enclosing;
    }

    // Defines a variable or replaces its value in this environment.
    void define (String name , Object value ) {
        values.put(name , value );
    }

    // Reads a name from the environment at its statically resolved distance.
    Object getAt(int distance, String name) {
        return ancestor(distance).values.get(name);
    }

    // Writes a name in the environment at its statically resolved distance.
    void assignAt(int distance, Token name, Object value) {
        ancestor(distance).values.put(name.lexeme, value);
    }

    // Walks a fixed number of enclosing links to reach a resolved scope.
    Environment ancestor(int distance) {
        Environment environment = this;
        for (int i = 0; i < distance; i++) {
            environment = environment.enclosing;
        }
        return environment;
    }

    // Updates an existing variable or reports an undefined name.
    void assign(Token name, Object value) {
        if (values.containsKey(name.lexeme)) {
            values.put(name.lexeme, value);
            return;
        }

        if (enclosing != null) {
            enclosing.assign(name, value);
            return;
        }

        throw new RuntimeError(name, "Undefined variable '" + name.lexeme + "'.");
    }

    // Returns a variable's value or reports an undefined name.
    Object get(Token name) {
        if (values.containsKey(name.lexeme)) {
            return values.get(name.lexeme);
        }

        if (enclosing !=null) return enclosing.get(name);

        throw new RuntimeError( name , "Undefined variable '" + name.lexeme + "'.");
    }
}
