package com.turtlepick.agent.core.instrument;

import com.turtlepick.agent.core.trace.RuntimeMethodBridge;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.AdviceAdapter;

import java.lang.reflect.Method;

final class SpringAopProxyInvokeAdapter extends AdviceAdapter {

    private static final String BRIDGE_OWNER =
            Type.getInternalName(RuntimeMethodBridge.class);

    private static final String ENTER_INTERFACE_DESC =
            Type.getMethodDescriptor(
                    Type.INT_TYPE,
                    Type.getType(Object.class),
                    Type.getType(Method.class),
                    Type.getType(Object[].class)
            );

    private static final String EXIT_RETURN_DESC =
            Type.getMethodDescriptor(Type.VOID_TYPE, Type.getType(Object.class), Type.INT_TYPE);

    private static final String EXIT_THROWABLE_ARGS_DESC =
            Type.getMethodDescriptor(
                    Type.VOID_TYPE,
                    Type.INT_TYPE,
                    Type.getType(Throwable.class),
                    Type.getType(Object[].class)
            );

    private final Label startLabel = new Label();
    private final Label endLabel = new Label();
    private final Label handlerLabel;

    private int methodIdLocal = -1;

    SpringAopProxyInvokeAdapter(
            MethodVisitor methodVisitor,
            int access,
            String name,
            String descriptor) {
        this(methodVisitor, access, name, descriptor, new Label());
    }

    SpringAopProxyInvokeAdapter(
            MethodVisitor methodVisitor,
            int access,
            String name,
            String descriptor,
            Label handlerLabel) {
        super(Opcodes.ASM9, methodVisitor, access, name, descriptor);
        this.handlerLabel = handlerLabel == null ? new Label() : handlerLabel;
    }

    @Override
    public void visitCode() {
        visitTryCatchBlock(startLabel, endLabel, handlerLabel, null);
        super.visitCode();
    }

    @Override
    protected void onMethodEnter() {
        methodIdLocal = newLocal(Type.INT_TYPE);
        push(0);
        storeLocal(methodIdLocal);

        loadArg(0);
        loadArg(1);
        loadArg(2);
        visitMethodInsn(INVOKESTATIC, BRIDGE_OWNER, "enterInterfaceMethod",
                ENTER_INTERFACE_DESC, false);
        storeLocal(methodIdLocal);

        visitLabel(startLabel);
    }

    @Override
    protected void onMethodExit(int opcode) {
        if (opcode == ATHROW) {
            return;
        }
        // invoke()는 Object를 반환한다(ARETURN). 프레임이 생긴 경우에만 반환값을 복제해 넘긴다.
        // 대상 메서드가 void인지는 브리지가 진입 때 받은 Method로 판정한다.
        Label skipLabel = new Label();
        loadLocal(methodIdLocal);
        visitJumpInsn(IFLE, skipLabel);
        dup();
        loadLocal(methodIdLocal);
        visitMethodInsn(INVOKESTATIC, BRIDGE_OWNER, "exitReturn", EXIT_RETURN_DESC, false);
        visitLabel(skipLabel);
    }

    @Override
    public void visitMaxs(int maxStack, int maxLocals) {
        visitLabel(endLabel);
        visitLabel(handlerLabel);

        int exceptionLocal = newLocal(Type.getType(Throwable.class));
        storeLocal(exceptionLocal);

        Label rethrowLabel = new Label();
        loadLocal(methodIdLocal);
        visitJumpInsn(IFLE, rethrowLabel);
        loadLocal(methodIdLocal);
        loadLocal(exceptionLocal);
        loadArg(2);
        visitMethodInsn(INVOKESTATIC, BRIDGE_OWNER, "exit", EXIT_THROWABLE_ARGS_DESC, false);
        visitLabel(rethrowLabel);

        loadLocal(exceptionLocal);
        throwException();

        super.visitMaxs(maxStack, maxLocals);
    }
}
