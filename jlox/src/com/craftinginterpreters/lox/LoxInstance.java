package com.craftinginterpreters.lox;

public class LoxInstance {

    private LoxClass klass;

    // Associates the instance with the class that created it.
    public LoxInstance(LoxClass klass) {
        this.klass = klass;
    }

    // Identifies the instance by its class when printed.
    @Override
    public String toString(){
        return klass.name + " instance";
    }
}
