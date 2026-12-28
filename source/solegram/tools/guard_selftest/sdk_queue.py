"""Stands in for client_utils.run_on_queue: the task is made while the plugin runs and called later by Java."""
import solegram_guard as _sg_guard


class ScopedRunnable:
    def __init__(self, fn):
        self.fn = fn
        self._sg_owner = _sg_guard.capture()  # run later from Java: as this plugin's

    def run(self):
        _sg_guard.call_as(getattr(self, '_sg_owner', None), self.fn)
