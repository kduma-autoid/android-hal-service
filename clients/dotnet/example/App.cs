using System.Text.Json;
using KDuma.AutoId.Hal.Client;

namespace Example;

public class App(HalClient client) : Application
{
    protected override Window CreateWindow(IActivationState? activationState) => new(new HalPage(client));
}

internal sealed class HalPage : ContentPage
{
    private readonly HalClient client;
    private readonly Label connection = new();
    private readonly Label auth = new();
    private readonly Label result = new();
    private readonly Label lastEvent = new();
    private readonly Label providerChange = new();
    private readonly Entry method = new() { Text = "demo.echo", Placeholder = "Method or method@provider" };
    private readonly Editor parameters = new()
    {
        Text = """{"text":"Hello from MAUI"}""", AutoSize = EditorAutoSizeOption.TextChanges,
    };
    private readonly Entry pattern = new() { Text = "demo.notice", Placeholder = "Event pattern" };
    private readonly List<IDisposable> observers = [];
    private IDisposable? subscription;

    public HalPage(HalClient client)
    {
        this.client = client;
        Content = new ScrollView
        {
            Content = new VerticalStackLayout
            {
                Padding = 20, Spacing = 10,
                Children =
                {
                    new Label { Text = "Android HAL", FontSize = 28, FontAttributes = FontAttributes.Bold },
                    connection, auth, providerChange,
                    new Label { Text = "Try demo.alpha locally, even without HAL Service or a token." },
                    method, parameters,
                    ActionButton("Run command", () => Run(client.ExecuteAsync(
                        method.Text?.Trim() ?? "", JsonElement.Parse(parameters.Text ?? "{}")))),
                    pattern,
                    ActionButton("Listen for events", Listen),
                    ActionButton("Emit demo.notice", () => Run(client.ExecuteAsync(
                        "demo.emit", JsonElement.Parse("""{"message":"Hello!"}""")))),
                    lastEvent,
                    ActionButton("Request HAL access", async () =>
                    {
                        var token = await client.RequestTokenAsync();
                        result.Text = $"Granted permissions: {string.Join(", ", token.Permissions)}";
                    }),
                    ActionButton("Describe devices", () => Run(client.GetDescribeAsync())),
                    ActionButton("Show status", () => Run(client.GetStatusAsync())),
                    result,
                },
            },
        };
    }

    protected override void OnAppearing()
    {
        base.OnAppearing();
        observers.Add(client.OnConnectionStateChanged(state => Show(connection, $"Service: {state}")));
        observers.Add(client.OnAuthStateChanged(state => Show(auth, $"Access: {state}")));
        observers.Add(client.OnProviderChanged(reason => Show(providerChange, $"Providers changed: {reason}")));
    }

    protected override void OnDisappearing()
    {
        subscription?.Dispose();
        subscription = null;
        lastEvent.Text = "";
        foreach (var observer in observers) observer.Dispose();
        observers.Clear();
        base.OnDisappearing();
    }

    private Task Listen()
    {
        subscription?.Dispose();
        lastEvent.Text = $"Listening for {pattern.Text}";
        subscription = client.Subscribe(pattern.Text?.Trim() ?? "",
            ev => Show(lastEvent, $"{ev.Name} from {ev.Source}: {ev.Data}"),
            error => Show(lastEvent, error.Message));
        return Task.CompletedTask;
    }

    private static void Show(Label label, string text) =>
        MainThread.BeginInvokeOnMainThread(() => label.Text = text);

    private async Task Run(Task<HalResult> command)
    {
        var response = await command;
        result.Text = $"{(response.ExecutedLocally ? "Local" : "Remote")} {response.Provider}\n{response.Body}";
    }

    private Button ActionButton(string text, Func<Task> action)
    {
        var button = new Button { Text = text };
        button.Clicked += async (_, _) =>
        {
            button.IsEnabled = false;
            try { await action(); }
            catch (HalException error) { result.Text = $"{error.Code}: {error.Message}"; }
            catch (JsonException) { result.Text = "Enter valid JSON parameters."; }
            catch (ArgumentException error) { result.Text = error.Message; }
            finally { button.IsEnabled = true; }
        };
        return button;
    }
}
