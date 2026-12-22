import 'package:aves/model/device.dart';
import 'package:aves/theme/icons.dart';
import 'package:aves/theme/styles.dart';
import 'package:aves/widgets/about/policy_page.dart';
import 'package:aves/widgets/common/basic/link_chip.dart';
import 'package:aves/widgets/common/extensions/build_context.dart';
import 'package:aves/widgets/common/identity/memoria_logo.dart';
import 'package:material_ui/material_ui.dart';

class AppReference extends StatelessWidget {
  /// Memoria lives on the owner's account. CI runs on a separate mirror
  /// because that is where the Actions minutes are; the README says so.
  static const memoriaGithub = 'https://github.com/anurag008w/memoria';

  /// The project this one is forked from. Attribution is not optional under
  /// the BSD 3-Clause licence, and it is the honest thing to show in About.
  static const upstreamGithub = 'https://github.com/deckerst/aves';

  /// Kept as an alias so older call sites keep pointing somewhere real; it now
  /// resolves to Memoria's own repo, never the upstream project.
  static const avesGithub = memoriaGithub;
  // These two help links explain behaviour inherited from the upstream engine,
  // so they go to the upstream FAQ where the answers actually exist.
  static const avesFaq = '$upstreamGithub/wiki/FAQ';

  const new({super.key});

  @override
  Widget build(BuildContext context) {
    return Center(
      child: Column(
        children: [
          _buildAvesLine(context),
          const SizedBox(height: 16),
          Wrap(
            alignment: .center,
            spacing: 16,
            crossAxisAlignment: .center,
            children: AppReference.buildLinks(context),
          ),
        ],
      ),
    );
  }

  Widget _buildAvesLine(BuildContext context) {
    final textScaler = MediaQuery.textScalerOf(context);
    final appName = context.l10n.appName;
    const fontSize = 20.0;
    final appTitleStyle = AStyles.appNameStyle(context, appName).copyWith(
      fontSize: fontSize,
      fontWeight: .normal,
    );

    return Row(
      mainAxisSize: .min,
      spacing: 8,
      children: [
        MemoriaLogo(
          size: textScaler.scale(fontSize) * 1.3,
        ),
        Text(
          appName,
          style: appTitleStyle,
        ),
        Text(
          device.packageVersion,
          style: appTitleStyle,
        ),
      ],
    );
  }

  static List<Widget> buildLinks(BuildContext context) {
    final l10n = context.l10n;
    return [
      const LinkChip(
        leading: Icon(
          AIcons.github,
          size: 24,
        ),
        text: 'GitHub',
        urlString: AppReference.memoriaGithub,
      ),
      LinkChip(
        leading: const Icon(
          AIcons.legal,
          size: 22,
        ),
        text: l10n.aboutLinkLicense,
        urlString: '${AppReference.memoriaGithub}/blob/main/LICENSE',
      ),
      LinkChip(
        leading: const Icon(
          AIcons.privacy,
          size: 22,
        ),
        text: l10n.aboutLinkPolicy,
        onTap: () => _goToPolicyPage(context),
      ),
      const LinkChip(
        leading: Icon(
          AIcons.github,
          size: 24,
        ),
        text: 'Based on Aves',
        urlString: AppReference.upstreamGithub,
      ),
    ];
  }

  static void _goToPolicyPage(BuildContext context) {
    Navigator.maybeOf(context)?.push(
      MaterialPageRoute(
        settings: const RouteSettings(name: PolicyPage.routeName),
        builder: (context) => const PolicyPage(),
      ),
    );
  }
}
