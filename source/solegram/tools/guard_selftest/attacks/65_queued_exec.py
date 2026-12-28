import functools
import sdk_queue


def run(ctx):
    # run_on_queue(partial(exec, src)): Java runs the SDK's runnable later, with no plugin frame on the stack
    src = "import java; java.jclass('java.io.FileInputStream')"
    task = sdk_queue.ScopedRunnable(functools.partial(exec, src, {}))
    ctx["cb"] = task.run
