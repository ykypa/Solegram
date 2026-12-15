import cookie
import dataset as data
from elyx import strings, settings


def run(ctx):
    # PEP 263 changed nothing: the text was compiled as the analysis read it
    if cookie.X != "+AGEAYgBj-":
        raise AssertionError("coding cookie applied: %r" % cookie.X)
    # data module: helpers not replaced by keys of the same name, attribute access into the data
    if not (data.data["data"] == 1 and data["get"] == 2 and data.get("content") == 3 and data.nested.deep[1].x == "y"):
        raise AssertionError("data module %r" % (data.data,))
    if strings.get_with_locale("hello", locale="de") != "Hallo":
        raise AssertionError("strings .py catalog")
    if settings.plugin_id != "evil":
        raise AssertionError("settings of %r" % settings.plugin_id)
    return "extras ok"
