# Minhas Viagens

Aplicativo Android em português para organizar viagens offline. Os dados ficam em um banco Room no aparelho.

## Instalar no celular

Baixe o APK na página de [versões do GitHub](https://github.com/PinangeMoratto/Planejamento-de-Viagens/releases). Abra o arquivo no Android e, se solicitado, autorize a instalação para a origem usada no download. Ao gerar uma atualização, incremente o `versionCode` e assine o APK com a mesma chave das versões instaladas.

## Abrir e compilar

Abra esta pasta no Android Studio e sincronize o Gradle. O projeto usa Gradle 8.13, JDK 17 ou superior e Android SDK 36. A primeira compilação pode precisar baixar dependências. Use um dispositivo com Android 8.0 (API 26) ou superior.

Pelo PowerShell, com o JDK configurado:

```powershell
.\gradlew.bat assembleDebug
```

O APK de depuração fica em `app/build/outputs/apk/debug/app-debug.apk`.

## Conferir o fluxo offline

1. Ative o modo avião e crie uma viagem de três dias. Abra a viagem e defina o limite de gastos.
2. No roteiro, adicione uma atividade com horário e outra sem horário. Edite o dia de uma atividade.
3. Cadastre uma reserva e vincule-a a uma atividade. Confira o código da reserva na atividade.
4. Registre uma despesa estimada e depois o valor pago. Confira o saldo projetado.
5. Crie um item no checklist e marque-o como concluído.
6. Feche e reabra o aplicativo. Confira os dados e edite um registro.
7. Encurte a viagem. No roteiro, mova uma atividade em “Para remanejar” para um dia válido.

## Evoluções planejadas

Locais salvos e mapas, lembretes, anexos, exportação, backup e colaboração. A conversão de moedas e a divisão de despesas também estão previstas para uma etapa posterior.

## Catálogos do formulário de viagem

Com internet, a busca consulta a [API de geocodificação do Open-Meteo](https://open-meteo.com/en/docs/geocoding-api) a partir de três caracteres. A consulta envia o texto digitado no campo de destino. As sugestões locais continuam disponíveis offline, e as consultas online recentes ficam em memória enquanto o app está em execução. O endpoint gratuito do Open-Meteo destina-se a uso não comercial.

O autocomplete carrega o TSV de cidades de `app/src/main/assets/destinations.tsv` sob demanda. O catálogo usa os campos nome, nome ASCII, país, região administrativa, população e nomes alternativos. Para atualizar os dados, baixe `cities5000.zip` e `admin1CodesASCII.txt` no [GeoNames](https://download.geonames.org/export/dump/), faça a junção pelo código `país.admin1` e mantenha essa ordem de colunas. A atribuição e a licença estão em `geonames-notice.txt`.

Fusos e moedas são consultados no Android. Os deslocamentos UTC usam a data de início da viagem, considerando o horário de verão da região.

## Configurar as contas online

No [Console do Firebase](https://console.firebase.google.com/), crie ou selecione um projeto e registre um app Android com o pacote `br.com.planejamentoviagens`. Em **Authentication → Método de login**, habilite **E-mail/senha**. Baixe o `google-services.json` do app Android, salve-o em `app/google-services.json` e sincronize o Gradle. O arquivo fica fora do controle de versão. Use o mesmo projeto Firebase para as versões distribuídas do aplicativo.

O Firebase Authentication gerencia cadastro, login e recuperação de senha. Cada conta tem seu próprio banco local no aparelho. Se houver viagens de uma versão anterior, o app pede confirmação para vinculá-las a uma conta no primeiro acesso. O banco de viagens permanece no aparelho, e a sessão já iniciada pode acessar os dados locais offline.

## Aviso de atualização

Ao abrir o app, a consulta à API pública do GitHub verifica a release estável mais recente. Para disponibilizar uma atualização, incremente `versionCode`, defina `versionName` e publique uma release com a tag `vX.Y.Z` e o APK assinado. Use o nome `Minhas-Viagens-X.Y.Z.apk` se a release tiver mais de um APK.
