package com.craftinginterpreters.lox;

import java.util.List;
import java.util.Map;

public class LoxClass implements LoxCallable{

    final String name ;
    // Stores behavior shared by every instance of this class.
    private final Map<String, LoxFunction> methods;
    final LoxClass superclass;


    // Keeps the class name and its methods for instance property lookup.
    public LoxClass(String name,  LoxClass superclass, Map<String,LoxFunction> methods) {
        this.name = name;
        this.superclass = superclass;
        this.methods = methods;

    }

    // Finds a method by name, leaving missing names for the instance to report.
    LoxFunction findMethod(String name) {
        if (methods.containsKey(name)) {
            return methods.get(name);
        }

        if (superclass!= null ){
            return superclass.findMethod(name);
        }
        return null;
    }

    // Prints a class value using its declared name.
    @Override
    public String toString(){
        return name;
    }

    // Calling a class creates an instance and runs its init method when present.
    @Override
    public Object call(Interpreter interpreter, List<Object> arguments) {
        LoxInstance instance = new LoxInstance(this);
        // Bind init so its this value refers to the new instance.
        LoxFunction initializer = findMethod("init");
        if (initializer != null) {
            initializer.bind(instance).call(interpreter, arguments);
        }
        return instance;
    }

    // A class accepts the same arguments as init, or none when init is absent.
    @Override
    public int arity() {
        LoxFunction initializer = findMethod("init");
        if (initializer == null) return 0;
        return initializer.arity();
    }
}
