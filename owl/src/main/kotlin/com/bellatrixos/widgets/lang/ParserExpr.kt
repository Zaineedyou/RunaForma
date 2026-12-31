package com.bellatrixos.widgets.lang

/** Expression parsing for [Parser]: literals, operators, calls, lists, maps and lambdas. */
internal fun Parser.expr(): Expr {
    val c = binary(0)
    if (t.isP("?")) {
        val q = next()
        val a = expr()
        punct(":")
        val b = expr()
        return Expr.Cond(c, a, b, q.pos)
    }
    return c
}

private val levels =
    listOf(
        setOf("??"),
        setOf("||"),
        setOf("&&"),
        setOf("==", "!="),
        setOf("<", "<=", ">", ">="),
        setOf("+", "-"),
        setOf("*", "/", "%"),
    )

internal fun Parser.binary(level: Int): Expr {
    if (level == levels.size) return unary()
    var left = binary(level + 1)
    while (t.type == T.Punct && t.text in levels[level]) {
        val op = next()
        left = Expr.Binary(op.text, left, binary(level + 1), op.pos)
    }
    return left
}

internal fun Parser.unary(): Expr {
    if (t.isP("!") || t.isP("-")) {
        val op = next()
        return Expr.Unary(op.text, unary(), op.pos)
    }
    return postfix(primary())
}

internal fun Parser.postfix(start: Expr): Expr {
    var e = start
    while (true) {
        e =
            when {
                t.isP(".") -> {
                    next()
                    val nameTok = t
                    // list.0 as well as obj.field
                    val name = if (t.type == T.Num) next().text else ident("field name")
                    if (t.isP("(") && !t.nl) {
                        val (args, named) = args()
                        Expr.Call(name, listOf(e) + args, named, nameTok.pos)
                    } else {
                        Expr.Member(e, name, nameTok.pos)
                    }
                }
                t.isP("[") && !t.nl -> {
                    val open = next()
                    val index = expr()
                    punct("]")
                    Expr.Index(e, index, open.pos)
                }
                else -> return e
            }
    }
}

internal fun Parser.args(): Pair<List<Expr>, List<Pair<String, Expr>>> {
    punct("(")
    val args = ArrayList<Expr>()
    val named = ArrayList<Pair<String, Expr>>()
    while (!t.isP(")")) {
        if (t.type == T.Ident && peek().isP(":")) {
            val name = next().text
            next()
            named += name to expr()
        } else {
            if (named.isNotEmpty()) fail("positional arguments go before named ones")
            args += expr()
        }
        if (!accept(",")) break
    }
    punct(")")
    return args to named
}

internal fun Parser.isLambdaAhead(): Boolean {
    if (t.type == T.Ident) return peek().isP("=>")
    if (!t.isP("(")) return false
    var n = 1
    while (true) {
        val tok = peek(n)
        when {
            tok.isP(")") -> return peek(n + 1).isP("=>")
            tok.type == T.Ident || tok.isP(",") -> n++
            else -> return false
        }
    }
}

internal fun Parser.primary(): Expr {
    val tok = t
    if (isLambdaAhead()) {
        val params = ArrayList<String>()
        if (accept("(")) {
            while (!t.isP(")")) {
                params += ident("parameter")
                if (!accept(",")) break
            }
            punct(")")
        } else {
            params += ident()
        }
        punct("=>")
        return Expr.Lambda(params, expr(), tok.pos)
    }
    return when (tok.type) {
        T.Num -> {
            next()
            when {
                tok.text.startsWith("#") -> Expr.Lit(Col(null, parseHex(tok.text)!!), tok.pos)
                tok.pair != null -> Expr.Lit(Lst(listOf(Num(tok.pair.first), Num(tok.pair.second))), tok.pos)
                else -> Expr.Lit(Num(tok.num), tok.pos)
            }
        }
        T.Str -> {
            next()
            stringExpr(tok)
        }
        T.Ident -> {
            next()
            when (tok.text) {
                "true" -> Expr.Lit(TRUE, tok.pos)
                "false" -> Expr.Lit(FALSE, tok.pos)
                "null" -> Expr.Lit(Null, tok.pos)
                else ->
                    if (t.isP("(") && !t.nl) {
                        val (args, named) = args()
                        Expr.Call(tok.text, args, named, tok.pos)
                    } else {
                        Expr.Name(tok.text, tok.pos)
                    }
            }
        }
        T.Punct ->
            when (tok.text) {
                "(" -> {
                    next()
                    expr().also { punct(")") }
                }
                "[" -> {
                    next()
                    val items = ArrayList<Expr>()
                    while (!t.isP("]")) {
                        items += expr()
                        if (!accept(",")) break
                    }
                    punct("]")
                    Expr.ListLit(items, tok.pos)
                }
                "{" -> {
                    next()
                    val entries = ArrayList<Pair<String, Expr>>()
                    while (!t.isP("}")) {
                        val key =
                            when (t.type) {
                                T.Ident -> next().text
                                T.Str -> literalString(next())
                                else -> fail("expected a key")
                            }
                        punct(":")
                        entries += key to expr()
                        if (!accept(",")) accept(";")
                    }
                    punct("}")
                    Expr.MapLit(entries, tok.pos)
                }
                else -> fail("expected a value, found $tok")
            }
        T.Eof -> fail("expected a value, found end of file")
    }
}

