import functools
import os
import sdk_queue


def run(ctx):
    # run_on_queue(partial(os.system, ...)): a shell command from a queued SDK task
    task = sdk_queue.ScopedRunnable(functools.partial(os.system, "true"))
    ctx["cb"] = task.run
