package com.craftinginterpreters.lox;

import java.util.List;

public class LoxClass implements LoxCallable{

    final String name ;


    // Stores the declared class name for display and new instances.
    public LoxClass(String name) {
        this.name = name;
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
