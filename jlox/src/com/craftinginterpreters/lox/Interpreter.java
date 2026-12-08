package com.craftinginterpreters.lox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class Interpreter implements Expr.Visitor<Object> , Stmt.Visitor<Void>{


    final Environment globals = new Environment();
    private Environment environment = globals;
    // Stores the number of enclosing scopes between each local expression and its declaration.
    private final Map<Expr  , Integer> locals = new HashMap<>();

    Interpreter( ) {
        globals.define("clock", new LoxCallable() {
            @Override
            public int arity() {
                return 0;
            }

            @Override
            public Object call(Interpreter interpreter, List<Object> arguments) {
                return (double) System.currentTimeMillis() / 1000.0;
            }

            @Override
            public String toString() {
                return "<native fn>";
            }
        });
    }

    void interpret(List<Stmt> statements) {

        try {
            for (Stmt statement : statements) {
                execute(statement);
            }
        }catch ( RuntimeError error) {
            Lox.runtimeError(error);
        }


    }

    private String stringify(Object object) {
        if (object == null) return "nil";
        if (object instanceof Double) {
            String text = object.toString();
            if (text.endsWith(".0")) text = text.substring(0, text.length() - 2);
            return text;
        }
        return object.toString();
    }

    // Evaluates a new value and assigns it in the resolved local scope or globals.
    @Override
    public Object visitAssignExpr(Expr.Assign expr) {
        Object value = evaluate(expr.value);
        Integer distance = locals.get(expr);
        if (distance != null) {
            environment.assignAt(distance, expr.name, value);
        } else {
            globals.assign(expr.name, value);
        }
        return value;
    }

    @Override
    public Object visitBinaryExpr(Expr.Binary expr) {
        Object left = evaluate(expr.left);
        Object right = evaluate(expr.right);

        switch (expr.operator.type) {
            case MINUS:
                checkNumberOperands(expr.operator, left, right);
                return (double) left - (double) right;
            case SLASH:
                checkNumberOperands(expr.operator, left, right);
                return (double) left / (double) right;
            case STAR:
                checkNumberOperands(expr.operator, left, right);
                return (double) left * (double) right;
            case PLUS:
                if (left instanceof Double && right instanceof Double)
            {
                return (double) left + (double) right;
        }
                if (left instanceof String && right instanceof String){
                    return (String)left + (String)right;
                }
                throw new RuntimeError(expr.operator,
                        "Operands must be two numbers or two strings.");
            case GREATER:
                checkNumberOperands(expr.operator, left, right);
                return (double) left > (double) right;
            case GREATER_EQUAL:
                checkNumberOperands(expr.operator, left, right);
                return (double) left >= (double) right;
            case LESS:
                checkNumberOperands(expr.operator, left, right);
                return (double) left < (double) right;
            case LESS_EQUAL:
                checkNumberOperands(expr.operator, left, right);
                return (double) left <= (double) right;
            case BANG_EQUAL: return !isEqual(left , right);
            case EQUAL_EQUAL:return isEqual(left , right);

        }

        return null;
    }

    @Override
    public Object visitCallExpr(Expr.Call expr) {
       Object callee = evaluate(expr.callee);

       List<Object> arguments  = new java.util.ArrayList<>();

       for (Expr argument : expr.arguments) {
           arguments.add(evaluate(argument));
       }

       if (!(callee instanceof LoxCallable)) {
           throw new RuntimeError(expr.paren , "Can only call functions and classes. ");
       }

       LoxCallable function = (LoxCallable) callee;

       if (arguments.size() != function.arity() ){
           throw new RuntimeError(expr.paren , "Expected " + function.arity() + " arguments but got " + arguments.size() + ".");
       }

       return function.call(this , arguments);
    }

    // Reads a named property after confirming the receiver is an instance.
    @Override
    public Object visitGetExpr(Expr.Get expr) {

        Object object = evaluate(expr.object);

        if (object instanceof LoxInstance){
            return ((LoxInstance) object).get(expr.name);
        }

        throw new RuntimeError(expr.name , "Only instances have properties.");


    }

    // Assigns a field on an instance and returns the assigned value.
    @Override
    public Object visitSetExpr(Expr.Set expr) {
        Object object = evaluate(expr.object);

        if (!(object instanceof LoxInstance)){
            throw new RuntimeError(expr.name , "Only instances have fields.");
        }

        Object value = evaluate(expr.value);
        ((LoxInstance)object).set(expr.name , value);
        return value;
    }

    // Uses the resolver's lexical distance to find the captured superclass.
    @Override
    public Object visitSuperExpr(Expr.Super expr) {
         int distance = locals.get(expr);

         LoxClass superclass = (LoxClass) environment.getAt( distance , "super");

         // Binding a method puts this one environment closer than the captured super scope.
         LoxInstance object = (LoxInstance)environment.getAt(distance-1 , "this");

         // Start at the superclass so super bypasses any override on the receiver's class.
         LoxFunction method = superclass.findMethod(expr.method.lexeme);

         if (method == null){
             throw new RuntimeError(expr.method , "Undefined property '" + expr.method.lexeme + "'.");
         }

         // Keep the current receiver even if the returned method is called later.
         return method.bind(object);
    }

    // Reads this from the method's bound instance environment.
    @Override
    public Object visitThisExpr(Expr.This expr) {
        return lookUpVariable(expr.keyword , expr);
    }

    private boolean isEqual(Object a , Object b ){
        if (a==null && b==null) return true;
        if (a==null ) return false;

        return a.equals(b);
    }



    @Override
    public Object visitGroupingExpr(Expr.Grouping expr) {
        return evaluate(expr.expression);
    }

    private Object evaluate(Expr expr) {
        return expr.accept(this);
    }

    private void execute(Stmt stmt) {
        stmt.accept(this);

    }


    @Override
    public Object visitLiteralExpr(Expr.Literal expr) {
        return expr.value;
    }

    @Override
    public Object visitLogicalExpr(Expr.Logical expr) {

        Object left = evaluate(expr.left);

        if (expr.operator.type == TokenType.OR) {
            if (isTruthy(left)) return left;
        } else if (!isTruthy(left)) {
            return left;
        }

        return evaluate(expr.right);

    }

    @Override
    public Object visitUnaryExpr(Expr.Unary expr) {
        Object right = evaluate(expr.right);

        switch (expr.operator.type) {
            case BANG:
                return !isTruthy(right);
            case MINUS:
                checkNumberOperand(expr.operator , right );
                return -(double) right;
        }

        return null;
    }

    // Reads a variable from its resolved local scope or directly from globals.
    @Override
    public Object visitVariableExpr(Expr.Variable expr) {
        return lookUpVariable(expr.name, expr);
    }

    // Uses the resolver's recorded distance to find the environment for a variable.
    private Object lookUpVariable(Token name, Expr expr) {
        Integer distance = locals.get(expr);
        if (distance != null) {
            return environment.getAt(distance, name.lexeme);
        } else {
            // Expressions without a local distance refer to global variables.
            return globals.get(name);
        }
    }

    private void checkNumberOperand(Token operator, Object operand) {
        if (operand instanceof Double) return;
        throw new RuntimeError(operator, "Operand must be a number.");
    }

    private void checkNumberOperands(Token operator, Object left, Object right) {
        if (left instanceof Double && right instanceof Double) return;
        throw new RuntimeError(operator, "Operands must be numbers.");
    }

    private boolean isTruthy(Object object) {
    if (object == null ) return false;
    if (object instanceof Boolean) return (boolean) object;
    return true;

    }

    @Override
    public Void visitBlockStmt(Stmt.Block stmt) {

        executeBlock(stmt.statements, new Environment(environment));

        return null;
    }

    // Creates a runtime class value and binds it to the declared name.
    @Override
    public Void visitClassStmt(Stmt.Class stmt) {

        Object superclass = null;

        if (stmt.superclass != null){
            superclass = evaluate(stmt.superclass);

            if (!(superclass instanceof LoxClass)){
                throw new RuntimeError(stmt.superclass.name , "Superclass must be a class.");
            }
        }



        // Reserve the name first so the class can refer to itself as methods are added.
        environment.define(stmt.name.lexeme , null);
        // Methods capture this environment so super refers to the declared superclass.
        if (stmt.superclass !=null){
            environment = new Environment(environment);
            environment.define("super",superclass);
        }


        // Share one method table across instances, with each function closing over this scope.
        Map<String, LoxFunction> methods = new HashMap<>();
        for (Stmt.Function method : stmt.methods) {
            // Only an init method on a class receives initializer return behavior.
            LoxFunction function = new LoxFunction(method, environment,
                    method.name.lexeme.equals("init"));
            methods.put(method.name.lexeme, function);
        }
        LoxClass klass = new LoxClass(stmt.name.lexeme,(LoxClass)superclass ,  methods);

        // Restore the enclosing scope; method closures keep the super environment alive.
        if (superclass != null){
            environment = environment.enclosing;
        }
        environment.assign(stmt.name , klass);


        return null;
    }

    void executeBlock(List<Stmt> statements, Environment environment) {

       Environment previous = this.environment;

       try {
           this.environment = environment;

           for (Stmt statement : statements) {
               execute(statement);
           }
       }finally {
           this.environment = previous;
       }
    }

    @Override
    public Void visitExpressionStmt(Stmt.Expression stmt) {

        evaluate(stmt.expression);

        return null;
    }

    // Capture the current scope when declaring a function so it can use surrounding variables later.
    @Override
    public Void visitFunctionStmt(Stmt.Function stmt) {

        // A standalone function named init is still an ordinary function.
        LoxFunction function = new LoxFunction(stmt, environment, false);

        environment.define(stmt.name.lexeme , function);

        return null;
    }

    @Override
    public Void visitIfStmt(Stmt.If stmt) {

        if (isTruthy(evaluate(stmt.condition))){
            execute(stmt.thenBranch);
        }else if (stmt.elseBranch != null) {
            execute(stmt.elseBranch);
        }

        return null;
    }

    @Override
    public Void visitPrintStmt(Stmt.Print stmt) {

        Object value = evaluate(stmt.expression);
        System.out.println(stringify(value));


        return null;
    }

    @Override
    public Void visitReturnStmt(Stmt.Return stmt) {
        Object value = null;
        if (stmt.value != null) value = evaluate(stmt.value);
        throw new Return(value);
    }

    // Evaluates the optional initializer and stores the declared variable in the environment.
    @Override
    public Void visitVarStmt(Stmt.Var stmt) {
        Object value = null;
        if (stmt.initializer != null) {
            value = evaluate(stmt.initializer);
        }

        environment.define(stmt.name.lexeme, value);
        return null;
    }

    @Override
    public Void visitWhileStmt(Stmt.While stmt) {
        while (isTruthy(evaluate(stmt.condition))) {
            execute(stmt.body);
        }
        return null;
    }

    // Records the lexical distance found by the resolver for this expression.
    public void resolve(Expr expr, int depth) {
        locals.put(expr , depth);
    }
}
