package com.craftinginterpreters.lox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.craftinginterpreters.lox.TokenType.*;



public class Parser {

    private static class ParseError extends RuntimeException {}

    private final List<Token> tokens;
    private int current = 0 ;


    public Parser(List<Token> tokens) {
        this.tokens = tokens;
    }

    // Parses the token stream as declarations so variable definitions are recognized.
    public List<Stmt> parse() {
        List<Stmt> statements = new java.util.ArrayList<>();
        while (!isAtEnd()) {
            statements.add(declaration());
        }
        return statements;

    }

    // Parses a variable declaration or a statement and recovers after a parse error.
    private Stmt declaration() {

        try {
            if (match(CLASS)) return classDeclaration();
            if (match(FUN)) return function("function");
            if (match(VAR)) return varDeclaration();

            return statement();
        } catch (ParseError error) {
            synchronize();
            return null;
        }

    }

    // Parses a class name and its methods into a single declaration statement.
    private Stmt classDeclaration() {

        Token name =consume(IDENTIFIER , "Expect class name.");

        Expr.Variable superclass = null;

        if (match(LESS)){
            consume(IDENTIFIER , "Expect superclass name. ");
            superclass = new Expr.Variable(previous());
        }

        consume(LEFT_BRACE , "Expect '{' before class body" );

        List<Stmt.Function> methods = new ArrayList<>();

        // Methods reuse function parsing without consuming a leading fun keyword.
        while (!check(RIGHT_BRACE) && !isAtEnd()){
            methods.add(function("method"));
        }

        consume(RIGHT_BRACE , "Expect '}' after class body.");

        return new Stmt.Class(name , superclass , methods);
    }

    private Stmt.Function function(String kind) {

        Token name = consume(IDENTIFIER, "Expect " + kind + " name.");

        consume( LEFT_PAREN, "Expect '(' after " + kind + " name.");

        List<Token> parameters = new ArrayList<>();

        if (!check(RIGHT_PAREN)){
            do {
                if (parameters.size() >= 255 ){
                    error(peek() , "Can't have more than 255 parameters. ");
                }

                parameters.add(
                        consume( IDENTIFIER, "Expect parameter name."));

            }while (match(COMMA));
        }

        consume(RIGHT_PAREN , "Expect ')' after parameters. ");

        consume(LEFT_BRACE , "Expect '{' before " + kind + " body.");

        List<Stmt> body = block();

        return new Stmt.Function(name , parameters , body);
    }

    // Builds a variable statement with an optional initializer and required semicolon.
    private Stmt varDeclaration() {

       Token name = consume(IDENTIFIER  , "Expect variable name.");

       Expr initializer = null;

       if (match(EQUAL))  {
           initializer = expression();
       }

       consume( SEMICOLON, "Expect ';' after variable declaration.");
       return new Stmt.Var(name, initializer);
    }

    private Stmt statement() {
        if (match(FOR)) return forStatement();
       if (match(IF)) return ifStatement();
       if (match(PRINT)) return printStatement();
       if (match(RETURN)) return returnStatement();
       if (match(WHILE)) return whileStatement();
       if (match(LEFT_BRACE)) return new Stmt.Block(block());
       return expressionStatement();
    }

    private Stmt forStatement() {
        // The three clauses of a for loop start after its opening parenthesis.
        consume(LEFT_PAREN, "Expect '(' after 'for'.");

        // The initializer runs once before the loop; it may be absent.
        Stmt initializer;
        if (match(SEMICOLON)) {
            // An immediate ';' means there is no initializer.
            initializer = null;
        } else if (match(VAR)) {
            // Parse a variable declaration such as "var i = 0;".
            initializer = varDeclaration();
        } else {
            // Otherwise parse an expression statement such as "i = 0;".
            initializer = expressionStatement();
        }

        // The condition is optional and is checked before every iteration.
        Expr condition = null;
        if (!check(SEMICOLON)) {
            // Read the condition only when the next token is not its closing ';'.
            condition = expression();
        }

        // Finish the condition clause, even when the condition was omitted.
        consume(SEMICOLON, "Expect ';' after loop condition.");

        // The increment is optional and runs after each execution of the body.
        Expr increment = null;
        if (!check(RIGHT_PAREN)) {
            // Parse an increment such as "i = i + 1" when one is present.
            increment = expression();
        }
        // The closing parenthesis ends the for loop's clauses.
        consume(RIGHT_PAREN, "Expect ')' after for clauses.");

        // Parse one statement as the body. A '{' makes statement() return a
        // Stmt.Block containing every statement between the braces.
        Stmt body = statement();
        if (increment != null) {
            // Wrap the entire body and then the increment in a new block.
            // If body is already a block, it becomes the first child of this one.
            body = new Stmt.Block(Arrays.asList(body, new Stmt.Expression(increment)));
        }

        // No condition means the loop continues until something else stops it.
        if (condition == null) condition = new Expr.Literal(true);

        // Reuse while loop execution: check the condition, then run the body.
        body = new Stmt.While(condition, body);

        // Put the initializer before the while loop in an outer block so its
        // variables are scoped to this for loop.
        if (initializer != null) body = new Stmt.Block(Arrays.asList(initializer, body));

        // Return the equivalent block/while tree; no separate For node is needed.
        return body;
    }

    private Stmt ifStatement() {
       consume(LEFT_PAREN , "Expect '(' after 'if'.");
       Expr condition = expression();
       consume(RIGHT_PAREN , "Expect '(' after 'if'.");

       Stmt thenBranch = statement();
       Stmt elseBranch = null;

       if (match(ELSE)) { elseBranch = statement(); } return new Stmt.If(condition , thenBranch , elseBranch);
    }

    private Stmt whileStatement() {
       consume(LEFT_PAREN, "Expect '(' after 'while'.");
       Expr condition = expression();
       consume(RIGHT_PAREN, "Expect ')' after condition.");
       Stmt body = statement();
       return new Stmt.While(condition, body);
    }


    private List<Stmt> block() {
       List<Stmt> statements = new java.util.ArrayList<>();

       while (!check(RIGHT_BRACE) && !isAtEnd()) {
           statements.add(declaration());
       }

       consume(RIGHT_BRACE, "Expect '}' after block.");
       return statements;
    }

    private Stmt expressionStatement() {
        Expr expr = expression();

        consume(SEMICOLON , "Expect ';' after expression.");
        return new Stmt.Expression(expr);
    }

    // Parses assignment at the lowest precedence so its value can be any expression.
    private Expr assignment() {
        // Parse the left side as an ordinary expression first: one token of lookahead
        // cannot tell whether it is an assignment until we reach the '=' token.
        Expr expr = or();

        // With no '=', the expression we already parsed is the whole expression.
        if (match(EQUAL)) {
            Token equals = previous();

            // Parse the right side with assignment() again, so a = b = 3
            // becomes a = (b = 3) instead of (a = b) = 3.
            Expr value = assignment();

            // A plain variable is a valid storage location; keep its name token
            // instead of evaluating the variable's old value.
            if (expr instanceof Expr.Variable) {
                Token name = ((Expr.Variable) expr).name;
                return new Expr.Assign(name, value);
            } else if (expr instanceof Expr.Get){
                // Property access can be assigned to, so retain its receiver and name.
                Expr.Get get = (Expr.Get) expr;
                return new Expr.Set(get.object , get.name , value);
            }

            // Other expressions, including (a), cannot receive a value.
            // Report the bad target without synchronizing: the right side is parsed.
            error(equals, "Invalid assignment target.");
        }

        return expr;
    }

    private Expr or() {

        Expr expr = and();

        while ( match(OR)){
            Token operator = previous();
            Expr right = and();
            expr = new Expr.Logical(expr, operator, right);
        }

        return expr;
        }

    private Expr and() {

        Expr expr = equality();

        while (match(AND)){

            Token operator = previous();
            Expr right = equality();
            expr = new Expr.Logical(expr , operator , right );
        }

        return expr;
}

    private Stmt printStatement() {
       Expr value = expression();
       consume(SEMICOLON , "Expect ';' after value. ");
       return new Stmt.Print(value);
    }

    private Stmt returnStatement() {
        Token keyword = previous();
        Expr value = null;
        if (!check(SEMICOLON)) {
            value = expression();
        }

        consume(SEMICOLON, "Expect ';' after return value.");
        return new Stmt.Return(keyword, value);
    }

    private Expr expression(){
        return assignment();
    }

    // Parses == and !=, wrapping comparison expressions in binary expressions.
    private Expr equality() {
        Expr expr = comparison();

        while (match(TokenType.BANG_EQUAL, TokenType.EQUAL_EQUAL)) {
            Token operator = previous();
            Expr right = comparison();
            expr = new Expr.Binary(expr, operator, right);
        }

        return expr;
    }

    // Parses <, <=, >, and >=, wrapping term expressions in binary expressions.
    private Expr comparison() {
        Expr expr = term();

        while (match(GREATER, GREATER_EQUAL,
                LESS, LESS_EQUAL)) {
            Token operator = previous();
            Expr right = term();
            expr = new Expr.Binary(expr, operator, right);
        }

        return expr;
    }

    // Parses + and -, wrapping factor expressions in binary expressions.
    private Expr term() {
       Expr expr = factor();

        while (match(MINUS, PLUS)) {
            Token operator = previous();
            Expr right = factor();
            expr = new Expr.Binary(expr, operator, right);
        }

        return expr;
    }

    // Parses * and /, wrapping unary expressions in binary expressions.
    private Expr factor() {
       Expr expr = unary();

        while (match(SLASH, STAR)) {
            Token operator = previous();
            Expr right = unary();
            expr = new Expr.Binary(expr, operator, right);
        }

        return expr;
    }

    // Parses ! and unary -, wrapping another unary expression or a primary expression.
    private Expr unary() {

        if (match(BANG ,MINUS ) ){
            Token operator = previous();
            Expr right = unary();
            return new Expr.Unary(operator, right);
        }

        return call();
    }

    private Expr call() {

        Expr expr = primary();

        while(true){
            if(match(LEFT_PAREN)){
                expr = finishCall(expr);
            }else if (match(DOT)){
                // Keep parsing so calls and property access can chain on the same receiver.
                Token name = consume(IDENTIFIER , "Expect property name after '.'. ");
                expr = new Expr.Get(expr , name );

            } else {
                break;
            }
        }

        return expr;

    }

    private Expr finishCall(Expr callee) {

        List<Expr> arguments = new ArrayList<>();

        if (!check(RIGHT_PAREN)) {
            do {
                arguments.add(expression());

            }while ( match(COMMA));
        }

        Token paren = consume(RIGHT_PAREN , " Expect ')' after arguments.");

        return new Expr.Call(callee, paren, arguments);
    }

    // Parses literals, grouped expressions, and variable references.
    private Expr primary() {
       if (match(FALSE)) return new Expr.Literal(false);
       if (match(TRUE)) return new Expr.Literal(true);
       if (match(NIL)) return new Expr.Literal(null);
       if (match(NUMBER, STRING)) return new Expr.Literal(previous().literal);

       if (match(LEFT_PAREN)) {
           Expr expr = expression();
           consume(RIGHT_PAREN, "Expect ')' after expression.");
           return new Expr.Grouping(expr);
       }

       if (match(SUPER)){
           Token keyword = previous();
           consume(DOT, "Expect '.' after 'super'.");
           Token method = consume(IDENTIFIER, "Expect superclass method name.");
           return new Expr.Super(keyword, method);
       }

       // Preserve the keyword so the resolver can check where this is used.
       if (match(THIS)) return new Expr.This(previous());

       // Turns an identifier into a variable expression for later evaluation.
       if (match(IDENTIFIER)){
           return new Expr.Variable(previous());
       }

       throw error(peek(), "Expect expression.");
    }

    private Token consume(TokenType type, String message) {
       if (check(type)) return advance();

       throw error(peek() , message);
    }

    private ParseError error(Token token, String message) {
        Lox.error(token , message);
        return new ParseError();
    }

    private void synchronize() {
        advance();

        while (!isAtEnd()){
            if (previous().type == SEMICOLON) return;

            switch (peek().type) {
                case CLASS:
                case FUN:
                case VAR:
                case FOR:
                case IF:
                case WHILE:
                case PRINT:
                case RETURN:
                    return;
                default:
                    advance();
            }
        }
    }

    // helper : Consumes the next token if it matches any of the given types.
    private boolean match(TokenType... types){
        for (TokenType type : types) {
            if (check(type)) {
                advance();
                return true;
            }
        }
        return false;
    }

    // helper : Checks whether the next token has the given type without consuming it.
    private boolean check(TokenType type) {
        if (isAtEnd()) return false;
        return peek().type == type;
    }

    // helper : Consumes and returns the next token unless parsing is at the end.
    private Token advance() {
        if (!isAtEnd()) current++;
        return previous();
    }
    // helper : Checks whether the next token is the end-of-file token.
    private boolean isAtEnd() {
        return peek().type == EOF ;
    }

    // helper : Returns the next token without consuming it.
    private Token peek() {
        return tokens.get(current);
    }

    // helper : Returns the most recently consumed token.
    private Token previous() {
        return tokens.get(current-1);
    }


}
