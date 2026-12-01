import os


DEFAULT_PROMPTS_FOLDER = "prompts"


def prompt_file_path(file_name: str, prompts_folder: str | None = None) -> str:
    if prompts_folder:
        custom_path = os.path.join(prompts_folder, file_name)
        if os.path.isfile(custom_path):
            return custom_path
    return os.path.join(DEFAULT_PROMPTS_FOLDER, file_name)
