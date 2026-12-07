package com.craftinginterpreters.lox;

import java.util.List;
import java.util.Map;

public class LoxClass implements LoxCallable{

    final String name ;
    // Stores behavior shared by every instance of this class.
    private final Map<String, LoxFunction> methods;


    // Keeps the class name and its methods for instance property lookup.
    public LoxClass(String name, Map<String, LoxFunction> methods) {
        this.name = name;
        this.methods = methods;
    }

    // Finds a method by name, leaving missing names for the instance to report.
    LoxFunction findMethod(String name) {
        if (methods.containsKey(name)) {
            return methods.get(name);
        }
        return null;
    }

    // Prints a class value using its declared name.
    @Override
    public String toString(){
        return name;
    }

    // Calling a class creates a fresh instance of that class.
    @Override
    public Object call(Interpreter interpreter, List<Object> arguments) {
        LoxInstance instance = new LoxInstance(this);

        return instance;
    }

    // Classes currently take no constructor arguments.
    @Override
    public int arity() {
        return 0;
    }
}
