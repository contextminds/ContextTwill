<?php
/**
 * Per-workspace skill catalog for the activate_skill tool.
 *
 * Every catalog entry is a skill FILE: skills/{typeId}/*.md (missing folder or typeId ->
 * skills/board), skill name = filename without .md, body = the file's contents.
 *
 * The workspace's aiTasks do not add entries of their own - a task is a POINTER to the file
 * named after its id, and its prompt is never a skill body (that prompt is what a member's
 * chip sends as their own message; a skill is a workflow written for an agent). So, per task:
 * - availableTo omits 'agent' -> the file named after it is removed from the catalog, and is
 *   therefore absent from names(), from the ${skillNames} enum and from find();
 * - available to agents but no {id}.md file -> logged and skipped, catalog otherwise intact;
 * - otherwise the file stays, and fills in a description if its frontmatter declares none:
 *   frontmatter 'description:' -> task agentDescription -> 'User-defined task: ' derivation.
 * A file matching no configured task is a plain built-in skill: its own frontmatter describes
 * it and it is always available to agents. Absent availableTo means both audiences.
 *
 * Audience is task routing, not authorization: every tool call is still authorized
 * independently. See bm-docs contracts/assistant-skill-catalog.md.
 *
 * aiTask.toolsToUse is intentionally NOT enforced here: the toolset is fixed
 * per request, so it stays a frontend request-time default (see design spec).
 */
class SkillCatalog
{
    const DEFAULT_TYPE_ID = 'board';

    static function skillsDir($typeId)
    {
        $base = __DIR__ . '/skills/';
        if (is_string($typeId) && preg_match('/^[a-zA-Z0-9_-]+$/', $typeId) && is_dir($base . $typeId)) {
            return $base . $typeId;
        }
        return $base . self::DEFAULT_TYPE_ID;
    }

    static function forCustomization(WorkspaceCustomization $c)
    {
        $catalog = [];
        $dir = self::skillsDir($c->typeId());
        foreach ((glob($dir . '/*.md') ?: []) as $file) {
            $name = basename($file, '.md');
            $catalog[$name] = [
                'name' => $name,
                'description' => self::frontmatterDescription($file),
                'source' => 'file',
                'path' => $file
            ];
        }
        foreach ($c->aiTasks() as $task) {
            $id = $task['id'];
            $audience = $task['availableTo'] ?? WorkspaceCustomization::TASK_AUDIENCES;
            if (!in_array('agent', $audience, true)) {
                // The task governs the file named after it; without this, availableTo:["user"]
                // would hide the task and leave its skill file activatable, which is no gate.
                unset($catalog[$id]);
                continue;
            }
            if (!isset($catalog[$id])) {
                error_log('SkillCatalog: aiTask "' . $id . '" is available to agents but has no skill file at '
                    . $dir . '/' . $id . '.md - skipping');
                continue;
            }
            $catalog[$id]['source'] = 'aiTask';
            if ($catalog[$id]['description'] === '') {
                $authored = $task['agentDescription'] ?? null;
                $catalog[$id]['description'] = is_string($authored) && $authored !== ''
                    ? $authored
                    : 'User-defined task: ' . $task['label'] . '. '
                        . mb_substr($task['prompt'], 0, 200);
            }
        }
        return array_values($catalog);
    }

    /** The 'description:' value from the leading '---' frontmatter block, or ''. */
    static function frontmatterDescription($file)
    {
        $content = @file_get_contents($file);
        if ($content === false || strpos($content, '---') !== 0) {
            return '';
        }
        $end = strpos($content, "\n---", 3);
        if ($end === false) {
            return '';
        }
        $frontmatter = substr($content, 3, $end - 3);
        if (preg_match('/^description:\s*(.+)$/m', $frontmatter, $m)) {
            return trim($m[1]);
        }
        return '';
    }

    static function names($catalog)
    {
        return array_values(array_map(function ($entry) {
            return $entry['name'];
        }, $catalog));
    }

    static function xml($catalog)
    {
        $xml = "<available_skills>\n";
        foreach ($catalog as $entry) {
            $escape = function ($s) {
                return str_replace(['&', '<', '>'], ['&amp;', '&lt;', '&gt;'], (string)$s);
            };
            $xml .= "  <skill> <name>" . $escape($entry['name']) . "</name> <description>"
                . $escape($entry['description']) . "</description> </skill>\n";
        }
        return $xml . '</available_skills>';
    }

    static function find(WorkspaceCustomization $c, $name)
    {
        foreach (self::forCustomization($c) as $entry) {
            if ($entry['name'] === $name) {
                return $entry;
            }
        }
        return null;
    }

    /** Skill body: the contents of the entry's file. Null on read failure. */
    static function body($entry)
    {
        if (!is_array($entry)) {
            return null;
        }
        $path = $entry['path'] ?? null;
        if (!is_string($path) || !is_file($path)) {
            return null;
        }
        $content = @file_get_contents($path);
        return $content === false ? null : $content;
    }
}
