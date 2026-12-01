<?php

/** Model configuration only: including this file never loads an SDK or credentials. */
class BedrockModelConfigurationException extends RuntimeException
{
}

class BedrockModelConfig
{
    private const MODELS = [
        'haiku' => ['family' => 'claude', 'defaultId' => 'eu.anthropic.claude-haiku-4-5-20251001-v1:0', 'thinking' => false],
        'sonnet' => ['family' => 'claude', 'defaultId' => 'eu.anthropic.claude-sonnet-4-6', 'thinking' => true],
        'opus' => ['family' => 'claude', 'defaultId' => 'eu.anthropic.claude-opus-4-7', 'thinking' => true],
        'gpt_sol' => ['family' => 'openai', 'defaultId' => null, 'thinking' => true],
        'gpt_luna' => ['family' => 'openai', 'defaultId' => null, 'thinking' => false],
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
    ];

    private $readEnvironment;

    public function __construct(?callable $readEnvironment = null)
    {
        $this->readEnvironment = $readEnvironment ?? 'getenv';
    }

    public function family(): string
    {
        $family = strtolower($this->environment('BEDROCK_MODEL_FAMILY'));
        if ($family === '') {
            return 'claude';
        }
        if (!isset(self::ROLES[$family])) {
            throw new BedrockModelConfigurationException('BEDROCK_MODEL_FAMILY must be claude or openai');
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

    public function model(string $alias, ?bool $thinking = null): array
    {
        $alias = strtolower($alias);
        if (!isset(self::MODELS[$alias])) {
            throw new InvalidArgumentException('Unknown Bedrock model alias');
        }
        $id = $this->optionalModelId($alias);
        if ($id === null) {
            throw new BedrockModelConfigurationException('Missing required environment variable ' . $this->modelIdVariable($alias));
        }
        if (!self::isValidModelId($id)) {
            throw new BedrockModelConfigurationException('Invalid model ID in ' . $this->modelIdVariable($alias));
        }
        $this->assertUniqueModelId($id);
        $enabled = $thinking ?? self::MODELS[$alias]['thinking'];
        return $this->selection($alias, $id, self::MODELS[$alias]['family'], $enabled);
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
        } elseif (isset(self::MODELS[strtolower($requested)])) {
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
            if ($this->optionalModelId($alias) !== $id) {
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

    private function optionalModelId(string $alias): ?string
    {
        $configured = $this->environment($this->modelIdVariable($alias));
        return $configured !== '' ? $configured : self::MODELS[$alias]['defaultId'];
    }

    private function modelIdVariable(string $alias): string
    {
        return 'BEDROCK_' . strtoupper($alias) . '_MODEL_ID';
    }

    private function environment(string $name): string
    {
        $value = call_user_func($this->readEnvironment, $name);
        return $value === false || $value === null ? '' : trim((string) $value);
    }
}
