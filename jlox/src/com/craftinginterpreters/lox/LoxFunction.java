package com.craftinginterpreters.lox;

import java.util.List;

public class LoxFunction implements LoxCallable{

    private final Stmt.Function declaration;
    // Keep the declaration scope alive for references made inside this function.
    private final Environment closure;
    // Distinguishes init methods from ordinary functions with the same name.
    private final boolean isInitializer;

    // Retains the declaration, its lexical scope, and its initializer role.
    public LoxFunction(Stmt.Function declaration, Environment closure,
                       boolean isInitializer) {
        this.declaration = declaration;
        this.closure = closure;
        this.isInitializer = isInitializer;
    }

    @Override
    public Object call(Interpreter interpreter, List<Object> arguments) {

        // Give each call its own parameter scope while retaining access to captured variables.
        Environment environment = new Environment(closure);

        for (int i = 0 ; i < declaration.params.size(); i++) {
            environment.define(declaration.params.get(i).lexeme, arguments.get(i));
        }

        try {
            interpreter.executeBlock(declaration.body, environment);
        } catch (Return returnValue) {
            // An early return from init still yields the instance being initialized.
            if (isInitializer) return closure.getAt(0, "this");
            return returnValue.value;
        }

        // Falling off the end of init also yields the instance instead of nil.
        if (isInitializer) return closure.getAt(0, "this");
        return null;
    }

    @Override
    public int arity() {
        return declaration.params.size();
    }

    @Override
    public String toString() {
        return "<fn "+declaration.name.lexeme + ">";
    }

    // Binds this method to its original receiver, even if called through another variable.
    public LoxFunction bind(LoxInstance instance) {

        // Put this between the method's parameter scope and its declaration closure.
        Environment environment = new Environment(closure);
        environment.define("this" , instance);
        return new LoxFunction(declaration, environment, isInitializer);
    }
}
