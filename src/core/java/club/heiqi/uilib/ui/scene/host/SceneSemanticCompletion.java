package club.heiqi.uilib.ui.scene.host;

import club.heiqi.uilib.ui.scene.semantics.SceneSemanticRequest.Result;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;

/** 请求只结算一次；显式回调在原批次执行，失败同时交给 Future 和原批次通道。 */
final class SceneSemanticCompletion {
    private enum RequestState { PENDING, RUNNING, FINISHED, CANCELLED }

    final CompletableFuture<Result> future;
    private BiConsumer<Result,Throwable> callback;
    private RequestState state = RequestState.PENDING;

    SceneSemanticCompletion(BiConsumer<Result,Throwable> callback) {
        this.callback = callback;
        future = new CompletableFuture<Result>() {
            @Override
            public boolean cancel(boolean mayInterruptIfRunning) {
                synchronized (SceneSemanticCompletion.this) {
                    if (state != RequestState.PENDING && state != RequestState.CANCELLED) return false;
                    state = RequestState.CANCELLED;
                    SceneSemanticCompletion.this.callback = null;
                }
                // Future 通知可执行调用者代码，统一留在状态裁决锁外。
                return super.cancel(false);
            }
        };
    }

    /** 与取消共用原子开始边界；已开始的 handler/Effect 按原批次完成，不回滚。 */
    synchronized boolean begin() {
        if (state != RequestState.PENDING) return false;
        state = RequestState.RUNNING;
        return true;
    }

    void finish(Result value,Throwable cause){
        BiConsumer<Result,Throwable> completion;
        synchronized (this) {
            if (state == RequestState.FINISHED || state == RequestState.CANCELLED) return;
            state = RequestState.FINISHED;
            completion = callback;
            callback = null;
        }
        Throwable failure=cause;
        try { if(completion!=null)completion.accept(value,cause); }
        catch(RuntimeException|Error error){
            if(failure==null)failure=error;
            else if(error!=failure)failure.addSuppressed(error);
        }
        if(failure==null)future.complete(value);else future.completeExceptionally(failure);
        if(cause==null){if(failure instanceof Error)throw (Error)failure;if(failure instanceof RuntimeException)throw (RuntimeException)failure;}
    }
}
