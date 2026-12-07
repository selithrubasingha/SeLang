package com.craftinginterpreters.lox;

import java.util.HashMap;
import java.util.Map;

public class LoxInstance {

    private LoxClass klass;
    // Stores fields separately for each instance, including fields whose value is nil.
    private final Map<String , Object> fields = new HashMap<>();

    // Associates the instance with the class that created it.
    public LoxInstance(LoxClass klass) {
        this.klass = klass;
    }

    // Identifies the instance by its class when printed.
    @Override
    public String toString(){
        return klass.name + " instance";
    }

    // Returns an existing field or reports a missing property at its source token.
    Object get(Token name){
        if (fields.containsKey(name.lexeme)){
            return fields.get(name.lexeme);
        }

        throw new RuntimeError(name , "Undefined property '" + name.lexeme + "'.");
    }

    // Stores or replaces a field on this instance.
    void set(Token name , Object value){
        fields.put(name.lexeme , value);
    }
}
