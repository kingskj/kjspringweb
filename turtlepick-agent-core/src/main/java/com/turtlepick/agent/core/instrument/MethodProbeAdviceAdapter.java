package com.turtlepick.agent.core.instrument;

import com.turtlepick.agent.core.trace.RuntimeMethodBridge;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.AdviceAdapter;

public final class MethodProbeAdviceAdapter extends AdviceAdapter {

    private static final String BRIDGE_OWNER =
            Type.getInternalName(RuntimeMethodBridge.class);

    private static final String ENTER_DESC =
            Type.getMethodDescriptor(
                    Type.VOID_TYPE,
                    Type.INT_TYPE,
                    Type.getType(String.class),
                    Type.getType(Object[].class)
            );

    private static final String EXIT_THROWABLE_ARGS_DESC =
            Type.getMethodDescriptor(
                    Type.VOID_TYPE,
                    Type.INT_TYPE,
                    Type.getType(Throwable.class),
                    Type.getType(Object[].class)
            );

    private static final String EXIT_RETURN_DESC =
            Type.getMethodDescriptor(Type.VOID_TYPE, Type.getType(Object.class), Type.INT_TYPE);

    private static final String EXIT_VOID_DESC = Type.getMethodDescriptor(Type.VOID_TYPE, Type.INT_TYPE);

    private final int methodId;
    private final String fqcnMethod;
    private final Type returnType;
    private final Label startLabel = new Label();
    private final Label endLabel = new Label();
    private final Label handlerLabel;

    protected MethodProbeAdviceAdapter(
            MethodVisitor methodVisitor,
            int access,
            String name,
            String descriptor,
            int methodId,
            String fqcnMethod) {
        this(methodVisitor, access, name, descriptor, methodId, fqcnMethod, new Label());
    }

    protected MethodProbeAdviceAdapter(
            MethodVisitor methodVisitor,
            int access,
            String name,
            String descriptor,
            int methodId,
            String fqcnMethod,
            Label handlerLabel) {
        super(Opcodes.ASM9, methodVisitor, access, name, descriptor);
        this.returnType = Type.getReturnType(descriptor);
        this.methodId = methodId;
        this.fqcnMethod = fqcnMethod;
        this.handlerLabel = handlerLabel == null ? new Label() : handlerLabel;
    }

    @Override
    public void visitCode() {
        visitTryCatchBlock(startLabel, endLabel, handlerLabel, null);
        super.visitCode();
    }

    @Override
    protected void onMethodEnter() {
        push(methodId);
        visitLdcInsn(fqcnMethod);
        loadArgArray();
        visitMethodInsn(INVOKESTATIC, BRIDGE_OWNER, "enter", ENTER_DESC, false);
        visitLabel(startLabel);
    }

    /**
     * 정상 종료. void는 exitVoid, 값 반환은 반환값을 복제(long·double은 DUP2)·박싱해 exitReturn에 넘긴다.
     * 복제본만 넘기므로 원래 반환값은 스택에 그대로 남는다. 예외 종료(ATHROW 포함)는 handler가 처리한다.
     */
    @Override
    protected void onMethodExit(int opcode) {
        if (opcode == ATHROW) {
            return;
        }
        if (opcode == RETURN) {
            push(methodId);
            visitMethodInsn(INVOKESTATIC, BRIDGE_OWNER, "exitVoid", EXIT_VOID_DESC, false);
            return;
        }
        if (opcode == LRETURN || opcode == DRETURN) {
            dup2();
        } else {
            dup();
        }
        valueOf(returnType);
        push(methodId);
        visitMethodInsn(INVOKESTATIC, BRIDGE_OWNER, "exitReturn", EXIT_RETURN_DESC, false);
    }

    @Override
    public void visitMaxs(int maxStack, int maxLocals) {
        visitLabel(endLabel);
        visitLabel(handlerLabel);

        int exceptionLocal = newLocal(Type.getType(Throwable.class));
        storeLocal(exceptionLocal);

        int argsLocal = newLocal(Type.getType(Object[].class));
        loadArgArray();
        storeLocal(argsLocal);

        push(methodId);
        loadLocal(exceptionLocal);
        loadLocal(argsLocal);
        visitMethodInsn(INVOKESTATIC, BRIDGE_OWNER, "exit", EXIT_THROWABLE_ARGS_DESC, false);

        loadLocal(exceptionLocal);
        throwException();

        super.visitMaxs(maxStack, maxLocals);
    }
}
