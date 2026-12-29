package com.mangaverse.desktop.ext

import com.googlecode.d2j.DexConstants.ACC_CONSTRUCTOR
import com.googlecode.d2j.DexConstants.ACC_PUBLIC
import com.googlecode.d2j.DexConstants.ACC_SYNTHETIC
import com.googlecode.d2j.DexLabel
import com.googlecode.d2j.Method
import com.googlecode.d2j.node.DexClassNode
import com.googlecode.d2j.node.DexCodeNode
import com.googlecode.d2j.node.DexFileNode
import com.googlecode.d2j.node.DexMethodNode
import com.googlecode.d2j.node.insn.BaseSwitchStmtNode
import com.googlecode.d2j.node.insn.DexLabelStmtNode
import com.googlecode.d2j.node.insn.JumpStmtNode
import com.googlecode.d2j.node.insn.MethodStmtNode
import com.googlecode.d2j.node.insn.Stmt0RNode
import com.googlecode.d2j.node.insn.Stmt2RNode
import com.googlecode.d2j.node.insn.TypeStmtNode
import com.googlecode.d2j.reader.BaseDexFileReader
import com.googlecode.d2j.reader.Op
import com.googlecode.d2j.visitors.DexFileVisitor

/**
 * Devolve às classes os construtores que o otimizador do Android (R8) tirou.
 *
 * Um construtor que só repassa os argumentos à classe mãe some, e quem cria o objeto passa a chamar direto o da mãe
 * (`new B` + `A.<init>`). O Android aceita; o Java não tem como representar, e o dex2jar 2.4.39 acaba criando um `A` no
 * lugar do `B`. Aqui, antes da conversão, `B` ganha de volta o construtor e a chamada volta a ser `B.<init>`.
 */
class DexConstructors(private val reader: BaseDexFileReader) : BaseDexFileReader by reader {

    override fun accept(visitor: DexFileVisitor) = accept(visitor, 0)

    override fun accept(visitor: DexFileVisitor, config: Int) {
        val dex = DexFileNode()
        reader.accept(dex, config)
        fix(dex)
        dex.accept(visitor)
    }

    private lateinit var classes: Map<String, DexClassNode>

    private fun fix(dex: DexFileNode) {
        classes = dex.clzs.associateBy { it.className }
        // cópia das listas: os construtores acrescentados já nascem certos
        for (c in dex.clzs) for (m in c.methods.orEmpty().toList()) m.codeNode?.let { fix(c, m, it) }
    }

    private fun fix(owner: DexClassNode, m: DexMethodNode, code: DexCodeNode) {
        val stmts = code.stmts
        if (stmts.none { it is MethodStmtNode && it.isInit() }) return
        val labels = HashMap<DexLabel, Int>()
        stmts.forEachIndexed { i, s -> if (s is DexLabelStmtNode) labels[s.label] = i }

        // que classe cada registrador guarda entre o "new" e o construtor, seguindo todos os caminhos do método
        val states = arrayOfNulls<Map<Int, String>>(stmts.size)
        val work = ArrayDeque<Int>()
        fun flow(to: Int, state: Map<Int, String>) {
            if (to >= stmts.size) return
            val old = states[to]
            val merged = if (old == null) state else old.filter { (r, t) -> state[r] == t }
            if (old == null || merged != old) { states[to] = merged; work += to }
        }
        val start = if (m.method.name == "<init>") {
            val self = code.totalRegister - m.method.parameterTypes.sumOf(::words) - 1
            mapOf(self to owner.superClass)
        } else emptyMap()
        flow(0, start)
        code.tryStmts.orEmpty().forEach { t -> t.handler.forEach { h -> labels[h]?.let { flow(it, emptyMap()) } } }

        while (work.isNotEmpty()) {
            val i = work.removeFirst()
            val s = stmts[i]
            var state = states[i]!!
            when {
                s is TypeStmtNode && s.op == Op.NEW_INSTANCE -> state = state + (s.a to s.type)
                s is Stmt2RNode && s.op in MOVES -> state = state[s.b]?.let { state + (s.a to it) } ?: (state - s.a)
            }
            if (s is JumpStmtNode) flow(labels.getValue(s.label), state)
            if (s is BaseSwitchStmtNode) s.labels.forEach { flow(labels.getValue(it), state) }
            if (s.op == null || s.op.canContinue()) flow(i + 1, state)
        }

        for (i in stmts.indices) {
            val s = stmts[i] as? MethodStmtNode ?: continue
            if (!s.isInit()) continue
            val type = states[i]?.get(s.args[0]) ?: continue
            val called = s.method.owner
            // em um construtor, this(...) chama a própria classe
            if (called == type || (called == owner.className && type == owner.superClass)) continue
            if (addConstructor(type, s.method)) stmts[i] = MethodStmtNode(s.op, s.args, Method(type, "<init>", s.method.proto))
        }
    }

    /** Garante em [type] um construtor igual a [target], que é de uma classe acima. `false` se não der. */
    private fun addConstructor(type: String, target: Method): Boolean {
        val c = classes[type] ?: return false
        if (c.methods == null) c.methods = ArrayList()
        if (c.methods.any { it.method.name == "<init>" && it.method.desc == target.desc }) return true
        val parent = c.superClass
        if (parent != target.owner && !addConstructor(parent, target)) return false
        val size = 1 + target.parameterTypes.sumOf(::words)
        val code = DexCodeNode().apply {
            totalRegister = size
            stmts.add(MethodStmtNode(Op.INVOKE_DIRECT_RANGE, IntArray(size) { it }, Method(parent, "<init>", target.proto)))
            stmts.add(Stmt0RNode(Op.RETURN_VOID))
        }
        c.methods.add(DexMethodNode(ACC_PUBLIC or ACC_SYNTHETIC or ACC_CONSTRUCTOR, Method(type, "<init>", target.proto)).apply { codeNode = code })
        return true
    }

    private fun MethodStmtNode.isInit() = (op == Op.INVOKE_DIRECT || op == Op.INVOKE_DIRECT_RANGE) && method.name == "<init>"

    private fun words(type: String) = if (type == "J" || type == "D") 2 else 1

    private companion object {
        val MOVES = setOf(Op.MOVE_OBJECT, Op.MOVE_OBJECT_FROM16, Op.MOVE_OBJECT_16)
    }
}
