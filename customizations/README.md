# Bundled types of workspaces

Each folder here is one type of workspace that comes with Twill. Its name is the `model.typeId` of the template.

| In `<typeId>/` | Content |
| --- | --- |
| `customization.json` | workspace template |
| `prompts/` | extraction prompts |
| `skills/` | assistant skills and `system-prompt.txt` |

**To change your installation, edit `data/customizations/` instead.** This folder is only the source for the images of `twill-ml` and `twill-apache`. On the first start, Twill copies the types from the images to `data/customizations/`, and from then on your copies are used.

To add a type, create its folder here and add its name to `bundled_types` in both copies of `apply-customizations.sh`, in `twill-ml/` and `twill-apache/lifecycle/`.

[Authoring a customization](../docs/customization-authoring.md) describes what the files must contain, which names must agree, and how to check them. The default prompts, which apply when a type has no file of its own, are in [twill-ml/prompts/](../twill-ml/prompts/).
