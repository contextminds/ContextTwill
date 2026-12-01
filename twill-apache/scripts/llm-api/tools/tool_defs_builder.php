<?php
/**
 * Expands tool-defs.template.json into a per-workspace tool list.
 *
 * Two placeholder kinds:
 * - string tokens substituted inside any string value (descriptions), including
 *   ${kbGraphName}, ${implicitWriteValue} and ${strategySubject} from framing();
 * - whole-value array tokens: a string that IS the token is replaced by an
 *   array (used for enum / default members).
 * A tool with "$requires": "strategicCategory" is dropped when the workspace
 * declares no strategicCategory property; "$requires": "skills" drops the
 * tool when the skill catalog is empty. The key is stripped otherwise.
 */
class ToolDefsBuilder
{
    private static $template = null;

    static function loadTemplate()
    {
        if (self::$template === null) {
            $raw = @file_get_contents(__DIR__ . '/tool-defs.template.json');
            $decoded = $raw === false ? null : json_decode($raw, true);
            if (!is_array($decoded)) {
                error_log('ToolDefsBuilder: tool-defs.template.json is missing or invalid JSON');
                $decoded = [];
            }
            self::$template = $decoded;
        }
        return self::$template;
    }

    static function build(WorkspaceCustomization $c)
    {
        $catalog = SkillCatalog::forCustomization($c);
        $framing = $c->framing();

        $arrayTokens = [
            '${itemTypeIds}' => $c->itemTypeIds(),
            '${transactionalTypeIds}' => $c->itemTypeIds('transactional'),
            '${defaultOverviewSections}' => $c->defaultOverviewSections(),
            '${strategicCategoryIds}' => $c->strategicCategoryIds(),
            '${defaultStrategyCategoryIds}' => $c->defaultStrategyCategoryIds(),
            '${skillNames}' => SkillCatalog::names($catalog),
        ];
        $stringTokens = [
            '${itemTypesProse}' => self::prose($c, $c->itemTypeIds()),
            '${transactionalProse}' => self::prose($c, $c->defaultOverviewSections()),
            '${structuralProse}' => self::prose($c, $c->itemTypeIds('structuralKnowledge')),
            '${strategicCategoriesProse}' => implode(', ', $c->strategicCategoryIds()),
            '${audienceProse}' => $c->audienceProse(),
            '${companyName}' => $c->companyName() ?? $framing['ownerFallback'],
            '${kbGraphName}' => $framing['graphName'],
            '${implicitWriteValue}' => $framing['implicitWriteValue'],
            '${strategySubject}' => $framing['strategySubject'],
            '${skillCatalogXml}' => SkillCatalog::xml($catalog),
        ];

        $tools = [];
        foreach (self::loadTemplate() as $tool) {
            if (!is_array($tool)) continue;
            $requires = $tool['$requires'] ?? null;
            unset($tool['$requires']);
            if ($requires === 'strategicCategory' && empty($c->strategicCategoryIds())) continue;
            if ($requires === 'skills' && empty($catalog)) continue;
            $tools[] = self::expand($tool, $arrayTokens, $stringTokens);
        }
        return $tools;
    }

    private static function expand($node, $arrayTokens, $stringTokens)
    {
        if (is_array($node)) {
            $out = [];
            foreach ($node as $key => $value) {
                $out[$key] = self::expand($value, $arrayTokens, $stringTokens);
            }
            return $out;
        }
        if (is_string($node)) {
            if (array_key_exists($node, $arrayTokens)) {
                return $arrayTokens[$node];
            }
            return strtr($node, $stringTokens);
        }
        return $node;
    }

    /** "topics, named entities, events, ..." from plural display names (fallback: the id). */
    private static function prose(WorkspaceCustomization $c, $ids)
    {
        $byId = [];
        foreach ($c->itemTypes() as $type) {
            $byId[$type['id']] = $type;
        }
        $parts = [];
        foreach ($ids as $id) {
            $plural = $c->resolveI18n($byId[$id]['displayName']['plural'] ?? null);
            $parts[] = is_string($plural) && $plural !== '' ? lcfirst($plural) : $id;
        }
        return implode(', ', $parts);
    }
}
