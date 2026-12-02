package com.craftinginterpreters.lox;

import java.util.List;

interface LoxCallable {

    Object call(Intepreter interpreter , List<Object> arguments);

    int arity();
}
