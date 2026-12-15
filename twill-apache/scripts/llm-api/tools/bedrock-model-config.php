<?php

/** Model configuration only: including this file never loads an SDK or credentials. */
class BedrockModelConfigurationException extends RuntimeException
{
}

class BedrockModelConfig
{
    private const MODELS = [
        'haiku' => ['family' => 'claude', 'thinking' => false],
        'sonnet' => ['family' => 'claude', 'thinking' => true],
        'opus' => ['family' => 'claude', 'thinking' => true],
        'gpt_sol' => ['family' => 'openai', 'thinking' => true],
        'gpt_luna' => ['family' => 'openai', 'thinking' => false],
        'litellm_basic' => ['family' => 'litellm', 'thinking' => false],
        'litellm_pro' => ['family' => 'litellm', 'thinking' => true],
    ];

    private const ROLES = [
        'claude' => [
            'default' => ['sonnet', false],
            'classifier' => ['haiku', false],
            'information' => ['sonnet', true],
            'deliverable' => ['opus', true],
            'document_date' => ['haiku', false],
            'document_compression' => ['haiku', false],
            'document_extraction' => ['sonnet', true],
        ],
        'openai' => [
            'default' => ['gpt_sol', false],
            'classifier' => ['gpt_luna', false],
            'information' => ['gpt_luna', false],
            'deliverable' => ['gpt_sol', true],
            'document_date' => ['gpt_luna', false],
            'document_compression' => ['gpt_luna', false],
            'document_extraction' => ['gpt_sol', true],
        ],
        'litellm' => [
            'default' => ['litellm_pro', false],
            'classifier' => ['litellm_basic', false],
            'information' => ['litellm_basic', false],
            'deliverable' => ['litellm_pro', true],
            'document_date' => ['litellm_basic', false],
            'document_compression' => ['litellm_basic', false],
            'document_extraction' => ['litellm_pro', true],
        ],
    ];

    private $readEnvironment;

    public function __construct(?callable $readEnvironment = null)
    {
        $this->readEnvironment = $readEnvironment;
    }

    public function family(): string
    {
        $family = strtolower($this->setting('bedrock_model_family'));
        if ($family === '') {
            return 'claude';
        }
        if (!isset(self::ROLES[$family])) {
            throw new BedrockModelConfigurationException('BEDROCK_MODEL_FAMILY must be claude, openai, or litellm');
        }
        return $family;
    }

    public function region(): string
    {
        return $this->environment('AWS_REGION') ?: 'eu-central-1';
    }

    public function aliases(): array
    {
        return array_keys(self::MODELS);
    }

    public static function isValidModelId($id): bool
    {
        return is_string($id) && $id !== '' && strlen($id) <= 200
            && preg_match('/^[A-Za-z0-9._:\\/-]+$/', $id) === 1;
    }

    private static function normalizeAlias(string $alias): string
    {
        $alias = strtolower($alias);
        return str_starts_with($alias, 'litellm:')
            ? 'litellm_' . substr($alias, strlen('litellm:'))
            : $alias;
    }

    public function model(string $alias, ?bool $thinking = null): array
    {
        $alias = self::normalizeAlias($alias);
        $definition = self::MODELS[$alias] ?? null;
        if ($definition === null) {
            throw new InvalidArgumentException('Unknown model alias');
        }
        $enabled = $thinking ?? $definition['thinking'];
        if ($definition['family'] === 'litellm') {
            $modelSetting = $alias === 'litellm_basic' ? 'litellm_basic_model_id' : 'litellm_pro_model_id';
            $id = $this->setting($modelSetting);
            if ($id === '') {
                throw new BedrockModelConfigurationException('Missing required model ID setting ' . strtoupper($modelSetting));
            }
            return [
                'alias' => $alias,
                'id' => $id,
                'family' => 'litellm',
                'adapter' => 'responses',
                'region' => null,
                'thinking' => $enabled,
                'options' => ['reasoning' => ['effort' => $enabled ? 'high' : 'low']],
            ];
        }
        $id = $this->bedrockModelId($alias);
        if ($id === '') {
            throw new BedrockModelConfigurationException('Missing required model ID setting ' . $this->modelIdVariable($alias));
        }
        if (!self::isValidModelId($id)) {
            throw new BedrockModelConfigurationException('Invalid model ID in ' . $this->modelIdVariable($alias));
        }
        $this->assertUniqueModelId($id);
        return $this->selection($alias, $id, $definition['family'], $enabled);
    }

    public function role(string $role): array
    {
        list($alias, $thinking) = $this->roleDefinition($role);
        return $this->model($alias, $thinking);
    }

    /** Backend services resolve their own model IDs from these logical aliases. */
    public function roleAlias(string $role): string
    {
        return $this->roleDefinition($role)[0];
    }

    private function roleDefinition(string $role): array
    {
        $family = $this->family();
        if (!isset(self::ROLES[$family][$role])) {
            throw new InvalidArgumentException('Unknown Bedrock model role');
        }
        return self::ROLES[$family][$role];
    }

    /** The classifier is injected; explicit selections never invoke it. */
    public function resolveRequest($requested, ?bool $thinking, callable $classify): array
    {
        if ($requested !== null && $requested !== '' && !self::isValidModelId($requested)) {
            throw new InvalidArgumentException('invalid model parameter');
        }
        // Validate the family even when an explicit model overrides its roles.
        $this->family();
        if ($requested === null || $requested === '') {
            $selection = $this->role('default');
            $mode = 'default';
            $requested = null;
        } elseif ($requested === 'auto') {
            $classification = call_user_func($classify, $this->role('classifier'));
            $selection = $this->role($classification === 'deliverable' ? 'deliverable' : 'information');
            $mode = 'auto';
        } elseif (isset(self::MODELS[self::normalizeAlias($requested)])) {
            $selection = $this->model($requested, $thinking);
            $mode = 'alias';
        } else {
            $selection = $this->explicitId($requested, $thinking);
            $mode = 'id';
        }
        $selection['requested'] = $requested;
        $selection['mode'] = $mode;
        return $selection;
    }

    /** Recognize configured IDs exactly; unknown IDs keep Converse pass-through. */
    public function explicitId($id, ?bool $thinking = null): array
    {
        if (!self::isValidModelId($id)) {
            throw new InvalidArgumentException('invalid model parameter');
        }
        if (str_starts_with(self::normalizeAlias($id), 'litellm_')) {
            return $this->model($id, $thinking);
        }
        $match = $this->assertUniqueModelId($id);
        if ($match !== null) {
            // An explicit ID has no thinking default, even if its alias does.
            return $this->model($match, $thinking ?? false);
        }
        return $this->selection(null, $id, 'claude', $thinking ?? false);
    }

    private function selection(?string $alias, string $id, string $family, bool $thinking): array
    {
        $options = [];
        if ($family === 'openai') {
            $options['reasoning'] = ['effort' => $thinking ? 'high' : ($alias === 'gpt_sol' ? 'low' : 'none')];
        } elseif ($thinking) {
            $options = [
                'additionalModelRequestFields' => ['thinking' => ['type' => 'adaptive']],
                'omitTemperature' => true,
            ];
        }
        return [
            'alias' => $alias,
            'id' => $id,
            'family' => $family,
            'adapter' => $family === 'openai' ? 'responses' : 'converse',
            'region' => $this->region(),
            'thinking' => $thinking,
            'options' => $options,
        ];
    }

    /** Optional configuration is inspected for ambiguity, never required here. */
    private function assertUniqueModelId(string $id): ?string
    {
        $match = null;
        foreach (self::MODELS as $alias => $definition) {
            if ($definition['family'] === 'litellm' || $this->bedrockModelId($alias) !== $id) {
                continue;
            }
            if ($match !== null) {
                throw new BedrockModelConfigurationException(
                    'Ambiguous model ID configured for ' . $this->modelIdVariable($match)
                    . ' and ' . $this->modelIdVariable($alias)
                );
            }
            $match = $alias;
        }
        return $match;
    }

    /** Read a direct Bedrock model ID without validating the routing configuration. */
    public function bedrockModelId(string $alias): string
    {
        return $this->setting(strtolower($this->modelIdVariable($alias)));
    }

    private function modelIdVariable(string $alias): string
    {
        return 'BEDROCK_' . strtoupper($alias) . '_MODEL_ID';
    }

    private function environment(string $name): string
    {
        $value = call_user_func($this->readEnvironment ?? 'getenv', $name);
        return $value === false || $value === null ? '' : trim((string) $value);
    }

    private function setting(string $key): string
    {
        if ($this->readEnvironment !== null) {
            return $this->environment(strtoupper($key));
        }
        require_once __DIR__ . '/../../settings.php';
        global $settings;
        return trim((string) ($settings[$key] ?? ''));
    }
}
