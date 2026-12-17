interface Window {
  HalForms?: {
    attach(host: HTMLElement, editor: HTMLTextAreaElement, method: string, options: {
      features?: readonly string[];
      onOutput(output?: string): void;
      onValidity(valid: boolean): void;
    }): { reset(): void; destroy(): void } | undefined;
  };
}
