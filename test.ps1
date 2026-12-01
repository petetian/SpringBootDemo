# SpringBootDemo REST and MCP tests.
# Start with the mcp-local profile before running this script.

param(
    [string]$BaseUrl = 'http://127.0.0.1:8080',
    [string]$SubscriptionId
)

$BaseUrl = $BaseUrl.TrimEnd('/')
$failedTests = 0

function Assert-Test {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) {
        throw $Message
    }
}

function Invoke-McpRequest {
    param([string]$Method, [hashtable]$Parameters, [switch]$Notification)

    $request = @{ jsonrpc = '2.0'; method = $Method; params = $Parameters }
    if (-not $Notification) {
        $script:mcpRequestId++
        $request.id = $script:mcpRequestId
    }
    $response = Invoke-WebRequest -UseBasicParsing -Method Post -Uri "$BaseUrl/mcp" `
        -Headers $script:mcpHeaders -ContentType 'application/json' `
        -Body ($request | ConvertTo-Json -Depth 20 -Compress) -TimeoutSec 15 -ErrorAction Stop
    if ($response.Headers['Mcp-Session-Id']) {
        $script:mcpHeaders['Mcp-Session-Id'] = [string](@($response.Headers['Mcp-Session-Id'])[0])
    }
    if ($Notification) {
        Assert-Test ($response.StatusCode -eq 202) "Notification $Method was not accepted."
        return
    }

    if ([string]$response.Headers['Content-Type'] -match 'text/event-stream') {
        $messages = @(
            foreach ($event in [regex]::Split([string]$response.Content, '\r?\n\r?\n')) {
                $data = @($event -split '\r?\n' |
                    Where-Object { $_.StartsWith('data:') } |
                    ForEach-Object { $_.Substring(5).TrimStart(' ') })
                if ($data.Count -gt 0) {
                    ($data -join "`n") | ConvertFrom-Json -ErrorAction Stop
                }
            }
        )
        $matching = @($messages | Where-Object { $_.id -eq $request.id })
        Assert-Test ($matching.Count -eq 1) "Expected one SSE response for $Method."
        $message = $matching[0]
    } else {
        $message = $response.Content | ConvertFrom-Json -ErrorAction Stop
    }
    Assert-Test ($message.jsonrpc -eq '2.0' -and $message.id -eq $request.id) `
        "Invalid JSON-RPC response for $Method."
    if ($null -ne $message.error) {
        throw "MCP $Method error $($message.error.code): $($message.error.message)"
    }
    Assert-Test ($null -ne $message.result) "Missing result for $Method."
    return $message.result
}

function Invoke-McpTool {
    param([string]$Name, [hashtable]$Arguments = @{})
    return Invoke-McpRequest -Method 'tools/call' -Parameters @{ name = $Name; arguments = $Arguments }
}

function Get-McpToolData {
    param($Result)
    Assert-Test ($Result.isError -ne $true) "Tool failed: $($Result.content | ConvertTo-Json -Depth 10 -Compress)"
    Assert-Test ($null -ne $Result.structuredContent) 'Tool returned no structured JSON.'
    return $Result.structuredContent
}

Write-Host "=== SpringBootDemo REST and MCP Tests: $BaseUrl ===" -ForegroundColor Cyan

# Test 1: Get all customers
Write-Host "`n[1] GET /customers - Get all customers" -ForegroundColor Yellow
try {
    $customers = Invoke-RestMethod "$BaseUrl/customers" -ErrorAction Stop
    Write-Host "Response: $($customers | ConvertTo-Json)" -ForegroundColor Green
} catch {
    $failedTests++
    Write-Host "Error: $_" -ForegroundColor Red
}

# Test 2: Create a customer
Write-Host "`n[2] POST /create - Create a customer" -ForegroundColor Yellow
try {
    $body = @{
        firstName = "Alice"
        lastName = "Walker"
        accountNumber = "A100200"
    } | ConvertTo-Json
    
    Write-Host "Request Body: $body" -ForegroundColor Cyan
    
    $response = Invoke-RestMethod -Method Post `
        -Uri "$BaseUrl/create" `
        -ContentType 'application/json' `
        -Body $body `
        -ErrorAction Stop
    
    Write-Host "Response: $($response | ConvertTo-Json)" -ForegroundColor Green
} catch {
    $failedTests++
    Write-Host "Error: $($_.Exception.Message)" -ForegroundColor Red
    if ($_.ErrorDetails) {
        Write-Host "Error Details: $($_.ErrorDetails.Message)" -ForegroundColor Red
    }
    if ($_ | Get-Member -Name Exception -ErrorAction SilentlyContinue) {
        if ($_.Exception -is [System.Net.Http.HttpRequestException]) {
            Write-Host "HTTP Error" -ForegroundColor Red
        }
    }
}

# Test 3: Get home endpoint
Write-Host "`n[3] GET / - Home endpoint" -ForegroundColor Yellow
try {
    $response = Invoke-RestMethod "$BaseUrl/" -ErrorAction Stop
    Write-Host "Response: $response" -ForegroundColor Green
} catch {
    $failedTests++
    Write-Host "Error: $_" -ForegroundColor Red
}

# Test 4: Get greeting endpoint
Write-Host "`n[4] GET /greeting - Greeting endpoint" -ForegroundColor Yellow
try {
    $response = Invoke-RestMethod "$BaseUrl/greeting" -ErrorAction Stop
    Write-Host "Response: $response" -ForegroundColor Green
} catch {
    $failedTests++
    Write-Host "Error: $_" -ForegroundColor Red
}

# Test 5: Health check
Write-Host "`n[5] GET /actuator/health - Health check" -ForegroundColor Yellow
try {
    $response = Invoke-RestMethod "$BaseUrl/actuator/health" -ErrorAction Stop
    Write-Host "Response: $($response | ConvertTo-Json)" -ForegroundColor Green
} catch {
    $failedTests++
    Write-Host "Error: $_" -ForegroundColor Red
}

# Test 6: MCP initialize and initialized notification
# Streamable HTTP can return either JSON or server-sent events (SSE).
$script:mcpHeaders = @{ Accept = 'application/json, text/event-stream' }
# The request helper increments this ID to match each JSON-RPC response.
$script:mcpRequestId = 0
try {
    Write-Host "`n[6] MCP initialize and initialized notification" -ForegroundColor Yellow
    # Negotiate the protocol before calling tools; the helper retains any returned session ID.
    $initialization = Invoke-McpRequest -Method 'initialize' -Parameters @{
        protocolVersion = '2025-11-25'
        # This test client does not offer optional capabilities such as sampling or elicitation.
        capabilities = @{}
        clientInfo = @{ name = 'SpringBootDemo-PowerShellTests'; version = '1.0.0' }
    }
    Assert-Test ($initialization.serverInfo.name -eq 'SpringBootDemo') 'Unexpected MCP server identity.'
    Assert-Test ($initialization.protocolVersion -in @('2025-11-25', '2025-06-18', '2025-03-26')) `
        'Server selected an unsupported MCP protocol version.'
    Assert-Test ($null -ne $initialization.capabilities.tools) 'Server does not advertise tools.'
    # Subsequent requests must use the negotiated version, which may differ from the offered version.
    $script:mcpHeaders['MCP-Protocol-Version'] = $initialization.protocolVersion
    # Complete the handshake with a one-way notification, acknowledged by HTTP 202.
    Invoke-McpRequest -Method 'notifications/initialized' -Parameters @{} -Notification
    Write-Host 'PASS: MCP handshake completed.' -ForegroundColor Green

    Write-Host "`n[7] MCP tools/list - Only approved read-only tools" -ForegroundColor Yellow
    $discovery = Invoke-McpRequest -Method 'tools/list' -Parameters @{}
    $names = @($discovery.tools | ForEach-Object { $_.name })
    Assert-Test ($names.Count -eq 2 -and 'list_customers' -in $names -and 'get_subscription' -in $names) `
        'Expected exactly list_customers and get_subscription.'
    foreach ($tool in $discovery.tools) {
        Assert-Test ($tool.annotations.readOnlyHint -eq $true -and $tool.annotations.destructiveHint -eq $false) `
            "Tool $($tool.name) is not marked read-only and non-destructive."
        Assert-Test ($null -ne $tool.inputSchema -and $null -ne $tool.outputSchema) `
            "Tool $($tool.name) is missing its schemas."
    }
    Write-Host 'PASS: Exactly two read-only tools discovered.' -ForegroundColor Green

    Write-Host "`n[8] MCP list_customers - Defaults and page metadata" -ForegroundColor Yellow
    $page = Get-McpToolData (Invoke-McpTool -Name 'list_customers')
    Assert-Test ($page.page -eq 0 -and $page.size -eq 20) 'Incorrect default pagination.'
    Assert-Test ($null -ne $page.customers -and @($page.customers).Count -le 20) 'Default page exceeds 20 customers.'
    Assert-Test ($page.totalElements -ge @($page.customers).Count -and
        $page.totalPages -eq [math]::Ceiling($page.totalElements / 20.0)) 'Incorrect pagination totals.'
    Write-Host 'PASS: Default page and totals are valid.' -ForegroundColor Green

    Write-Host "`n[9] MCP list_customers - Minimum, maximum, ordering, and beyond-end pages" -ForegroundColor Yellow
    foreach ($size in @(1, 100)) {
        $bounded = Get-McpToolData (Invoke-McpTool -Name 'list_customers' -Arguments @{ size = $size })
        Assert-Test ($bounded.size -eq $size -and
            @($bounded.customers).Count -eq [math]::Min($size, $bounded.totalElements)) "Incorrect page size $size."
        $rows = @($bounded.customers)
        for ($i = 1; $i -lt $rows.Count; $i++) {
            Assert-Test ($rows[$i - 1].id -lt $rows[$i].id) 'Customers are not ordered by ascending ID.'
        }
        if ($bounded.totalPages -gt 1) {
            $next = Get-McpToolData (Invoke-McpTool -Name 'list_customers' -Arguments @{ page = 1; size = $size })
            Assert-Test ($next.page -eq 1 -and $next.customers[0].id -gt $rows[-1].id) 'Customer pages overlap.'
        }
        $empty = Get-McpToolData (Invoke-McpTool -Name 'list_customers' `
            -Arguments @{ page = $bounded.totalPages; size = $size })
        Assert-Test (@($empty.customers).Count -eq 0) 'A beyond-end page should be empty.'
    }
    Write-Host 'PASS: Page boundaries and ordering are valid.' -ForegroundColor Green

    Write-Host "`n[10] MCP list_customers - Invalid arguments return tool errors" -ForegroundColor Yellow
    foreach ($arguments in @(@{ page = -1 }, @{ size = 0 }, @{ size = 101 },
            @{ page = [int]::MaxValue; size = 100 }, @{ page = 'not-a-number' })) {
        $result = Invoke-McpTool -Name 'list_customers' -Arguments $arguments
        Assert-Test ($result.isError -eq $true -and @($result.content).Count -gt 0) `
            'Invalid customer arguments did not produce an explicit tool error.'
    }
    Write-Host 'PASS: Invalid customer arguments rejected.' -ForegroundColor Green

    Write-Host "`n[11] MCP get_subscription - Missing, blank, unknown, and wrong-type identifiers" -ForegroundColor Yellow
    foreach ($arguments in @(@{}, @{ subscriptionId = ' ' }, @{ subscriptionId = 123 },
            @{ subscriptionId = "missing-$([guid]::NewGuid())" })) {
        $result = Invoke-McpTool -Name 'get_subscription' -Arguments $arguments
        Assert-Test ($result.isError -eq $true -and @($result.content).Count -gt 0) `
            'Invalid subscription lookup did not produce an explicit tool error.'
    }
    Write-Host 'PASS: Invalid subscription lookups rejected.' -ForegroundColor Green

    if ($SubscriptionId) {
        Write-Host "`n[12] MCP get_subscription - Existing subscription" -ForegroundColor Yellow
        $subscription = Get-McpToolData (Invoke-McpTool -Name 'get_subscription' `
            -Arguments @{ subscriptionId = $SubscriptionId })
        Assert-Test ($subscription.subscriptionId -eq $SubscriptionId -and $subscription.id -gt 0) `
            'Subscription result does not match the requested business identifier.'
        Write-Host 'PASS: Existing subscription returned.' -ForegroundColor Green
    } else {
        Write-Host "`n[12] SKIP: Pass -SubscriptionId with an existing ID to test successful lookup; no subscriptions are seeded." `
            -ForegroundColor Yellow
    }

    Write-Host "`n[13] MCP tools/call list_customers - Get customers through /mcp" -ForegroundColor Yellow
    $customerPage = Get-McpToolData (Invoke-McpTool -Name 'list_customers' -Arguments @{ page = 0; size = 20 })
    $customerRows = @($customerPage.customers)
    Assert-Test ($customerRows.Count -gt 0) 'Expected customers after the REST customer-creation test.'
    foreach ($customer in $customerRows) {
        Assert-Test ($customer.id -gt 0) 'MCP returned a customer without a valid ID.'
        foreach ($field in @('id', 'firstName', 'lastName', 'accountNumber', 'createdAt', 'updatedAt')) {
            Assert-Test ($field -in $customer.PSObject.Properties.Name) "MCP customer is missing field '$field'."
        }
    }
    Write-Host "Response: $($customerPage | ConvertTo-Json -Depth 10)" -ForegroundColor Green
    Write-Host 'PASS: Customers retrieved through MCP.' -ForegroundColor Green
} catch {
    $failedTests++
    Write-Host "MCP tests failed: $($_.Exception.Message)" -ForegroundColor Red
    Write-Host 'Ensure the app is running with --spring.profiles.active=mcp-local.' -ForegroundColor Yellow
} finally {
    if ($script:mcpHeaders.ContainsKey('Mcp-Session-Id')) {
        try {
            Invoke-WebRequest -UseBasicParsing -Method Delete -Uri "$BaseUrl/mcp" `
                -Headers $script:mcpHeaders -TimeoutSec 15 -ErrorAction Stop | Out-Null
            Write-Host 'MCP session closed.' -ForegroundColor Green
        } catch {
            $failedTests++
            Write-Host "MCP session cleanup failed: $($_.Exception.Message)" -ForegroundColor Red
        }
    }
}

if ($failedTests -gt 0) {
    Write-Host "`n=== Tests failed: $failedTests failure(s) ===" -ForegroundColor Red
    exit 1
}
Write-Host "`n=== All executed tests passed ===" -ForegroundColor Cyan
exit 0
