package org.telegram.plugin

import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.InstrumentationParameters
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/**
 * Solegram's own fonts reach every piece of text drawn with a Paint.
 *
 * Most of Telegram draws text with a `new Paint()` / `new TextPaint()` that never gets a typeface, so Android draws it
 * in the system default. Android does not let an app change that default any more, so instead, right after every such
 * paint is made, `SolegramFonts.adopt(paint)` gives it the font the user chose (it does nothing when none is chosen or
 * when the paint already has one), and every `paint.setTypeface(t)` goes through `SolegramFonts.sgSetTypeface`, which
 * turns a `null` ("the default") into the chosen font as well. Every `paint.setTextSize(s)` goes through
 * `SolegramFonts.sgSetTextSize`, so Roboto Flex (the base font) can use its optical size for that text size.
 *
 * Only the app's own code (org.telegram.*, com.solegram.*) is changed; SolegramFonts itself is left alone.
 */
abstract class SolegramFontsInstrumentation : AsmClassVisitorFactory<InstrumentationParameters.None> {

    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor {
        return object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(
                access: Int, name: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?
            ): MethodVisitor {
                return PaintVisitor(super.visitMethod(access, name, descriptor, signature, exceptions))
            }
        }
    }

    override fun isInstrumentable(classData: ClassData): Boolean {
        val n = classData.className
        return (n.startsWith("org.telegram.") || n.startsWith("com.solegram."))
            && !n.startsWith("com.solegram.messenger.SolegramFonts")
            // the font screen's previews draw Roboto / the phone's font on purpose
            && !n.startsWith("com.solegram.messenger.ui.SolegramFont")
    }
}

private const val PAINT = "android/graphics/Paint"
private const val TEXT_PAINT = "android/text/TextPaint"
private const val FONTS = "com/solegram/messenger/SolegramFonts"

private class PaintVisitor(mv: MethodVisitor?) : MethodVisitor(Opcodes.ASM9, mv) {

    /** The types of the objects being made (NEW … <init>), innermost last. */
    private val news = ArrayList<String>()
    private var grew = false

    override fun visitTypeInsn(opcode: Int, type: String) {
        if (opcode == Opcodes.NEW) {
            news.add(type)
        }
        super.visitTypeInsn(opcode, type)
    }

    override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
        if (opcode == Opcodes.INVOKEVIRTUAL && (owner == PAINT || owner == TEXT_PAINT)
            && name == "setTypeface" && descriptor == "(Landroid/graphics/Typeface;)Landroid/graphics/Typeface;"
        ) {
            // same stack: (paint, typeface) -> typeface
            super.visitMethodInsn(
                Opcodes.INVOKESTATIC, FONTS, "sgSetTypeface",
                "(Landroid/graphics/Paint;Landroid/graphics/Typeface;)Landroid/graphics/Typeface;", false
            )
            return
        }
        if (opcode == Opcodes.INVOKEVIRTUAL && (owner == PAINT || owner == TEXT_PAINT)
            && name == "setTextSize" && descriptor == "(F)V"
        ) {
            // same stack: (paint, size) -> nothing; Roboto Flex then picks the optical size for that text size
            super.visitMethodInsn(Opcodes.INVOKESTATIC, FONTS, "sgSetTextSize", "(Landroid/graphics/Paint;F)V", false)
            return
        }
        super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
        if (opcode == Opcodes.INVOKESPECIAL && name == "<init>" && news.isNotEmpty() && news[news.size - 1] == owner) {
            // the object made by the matching NEW is now on the stack (a super(...) / this(...) call has no NEW)
            news.removeAt(news.size - 1)
            if (owner == PAINT || owner == TEXT_PAINT) {
                super.visitInsn(Opcodes.DUP)
                super.visitMethodInsn(Opcodes.INVOKESTATIC, FONTS, "adopt", "(Landroid/graphics/Paint;)V", false)
                grew = true
            }
        }
    }

    override fun visitMaxs(maxStack: Int, maxLocals: Int) {
        // one more slot for the DUP (frames are copied: nothing else on the stack changes)
        super.visitMaxs(if (grew) maxStack + 1 else maxStack, maxLocals)
    }
}
